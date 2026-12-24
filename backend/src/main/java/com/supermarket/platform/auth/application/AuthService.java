package com.supermarket.platform.auth.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.auth.application.OtpService.Challenge;
import com.supermarket.platform.auth.application.OtpService.Purpose;
import com.supermarket.platform.auth.application.OtpService.Verified;
import com.supermarket.platform.auth.application.SessionService.Tokens;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.ratelimit.RateLimiter;
import com.supermarket.platform.common.validation.PhoneNumbers;
import com.supermarket.platform.common.web.ClientInfo;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.user.application.AccountService;
import com.supermarket.platform.user.application.AccountService.RegistrationDetails;
import com.supermarket.platform.user.domain.User;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * The sign-in flows. Nothing here says whether a number or email has an account until the caller has proved it is theirs.
 * Deliberately not transactional: it waits on SMS and hashing, which must not hold a database connection.
 */
@Service
public class AuthService {

    /** Exactly one of the two is set: tokens when signed in, a challenge when a code is still needed. */
    public record LoginResult(Tokens tokens, Challenge challenge) {
    }

    public record SignInResult(Tokens tokens, boolean newAccount) {
    }

    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);
    private static final RegistrationDetails NO_DETAILS = new RegistrationDetails(null, null, null);

    private final OtpService otp;
    private final SessionService sessions;
    private final AccountService accounts;
    private final AuditService audit;
    private final PasswordEncoder passwords;
    private final PhoneNumbers phoneNumbers;
    private final RateLimiter rateLimiter;
    private final ObjectMapper json;
    private final String unmatchableHash;

    AuthService(OtpService otp, SessionService sessions, AccountService accounts, AuditService audit,
                PasswordEncoder passwords, PhoneNumbers phoneNumbers, RateLimiter rateLimiter, ObjectMapper json) {
        this.otp = otp;
        this.sessions = sessions;
        this.accounts = accounts;
        this.audit = audit;
        this.passwords = passwords;
        this.phoneNumbers = phoneNumbers;
        this.rateLimiter = rateLimiter;
        this.json = json;
        this.unmatchableHash = passwords.encode(UUID.randomUUID().toString());
    }

    /** Holds the sign-up details until the code is confirmed. No account exists before that. */
    public Challenge register(String phone, String fullName, String email, String password) {
        return sendSignInCode(phone, () -> new RegistrationDetails(
                fullName, email == null ? null : normalizeEmail(email), password == null ? null : passwords.encode(password)));
    }

    /** Works for new numbers too: confirming the code then creates the account. */
    public Challenge requestSignInCode(String phone) {
        return sendSignInCode(phone, () -> NO_DETAILS);
    }

    private Challenge sendSignInCode(String phone, Supplier<RegistrationDetails> details) {
        return otp.send(Purpose.SIGN_IN, phoneNumbers.normalize(phone), () -> write(details.get()));
    }

    /** Completes a registration, an OTP sign-in, or the second step of a password sign-in. */
    public SignInResult verifySignInCode(UUID challengeId, String code) {
        Verified verified = otp.verify(challengeId, code, Purpose.SIGN_IN, Purpose.SECOND_FACTOR);
        if (verified.purpose() == Purpose.SECOND_FACTOR) {
            return new SignInResult(openSession(accounts.get(UUID.fromString(verified.payload()))), false);
        }
        Optional<User> existing = accounts.findByPhone(verified.destination());
        if (existing.isEmpty()) {
            User created = accounts.createCustomer(verified.destination(), read(verified.payload()));
            return new SignInResult(openSession(created), true);
        }
        // An existing account keeps its own details: a second registration must not replace its password.
        User user = existing.get();
        if (!user.mayLoginWithOtpAlone()) {
            audit.userFailure(user.getId(), "LOGIN", "PASSWORD_REQUIRED");
            throw ApiException.forbidden("PASSWORD_LOGIN_REQUIRED", "This account must sign in with a password.");
        }
        return new SignInResult(openSession(user), false);
    }

    /** @param identifier a mobile number, or an email address that has been verified */
    public LoginResult login(String identifier, String password) {
        boolean isEmail = identifier.contains("@");
        String normalized = isEmail ? normalizeEmail(identifier) : phoneNumbers.normalize(identifier);
        String ip = ClientInfo.current().ipAddress();
        rateLimiter.check("login:ip:" + ip, 50, LOGIN_WINDOW);
        // The tight limit is per account and address, so an attacker elsewhere cannot easily lock the owner out.
        rateLimiter.check("login:pair:" + normalized + ":" + ip, 8, LOGIN_WINDOW);
        rateLimiter.check("login:account:" + normalized, 40, LOGIN_WINDOW);

        Optional<User> found = isEmail ? accounts.findByVerifiedEmail(normalized) : accounts.findByPhone(normalized);
        String hash = found.map(User::getPasswordHash).orElse(null);
        // Always do the hashing work, so the reply takes as long for an unknown account as for a known one.
        boolean matches = passwords.matches(password, hash == null ? unmatchableHash : hash);
        if (hash == null || !matches) {
            audit.userFailure(found.map(User::getId).orElse(null), "LOGIN", "BAD_CREDENTIALS");
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "The details you entered are not correct.");
        }
        User user = found.get();
        requireActive(user);
        if (user.needsSecondFactor()) {
            return new LoginResult(null, otp.send(Purpose.SECOND_FACTOR, user.getPhone(), () -> user.getId().toString()));
        }
        return new LoginResult(openSession(user), null);
    }

    /** Sends a code whether or not the number has an account, so the reply gives nothing away. */
    public Challenge requestPasswordReset(String phone) {
        return otp.send(Purpose.PASSWORD_RESET, phoneNumbers.normalize(phone), () -> "");
    }

    /** Also how a new staff member, or a customer who has only used codes, sets a first password. */
    public void resetPassword(UUID challengeId, String code, String newPassword) {
        String phone = otp.verify(challengeId, code, Purpose.PASSWORD_RESET).destination();
        User user = accounts.findByPhone(phone)
                .orElseThrow(() -> ApiException.notFound("There is no account for this number."));
        requireActive(user);
        accounts.setPassword(user.getId(), passwords.encode(newPassword), "PASSWORD_RESET");
        sessions.revokeAll(user.getId(), null, "PASSWORD_RESET");
    }

    public void changePassword(CurrentUser current, String currentPassword, String newPassword) {
        rateLimiter.check("password-change:" + current.id(), 5, LOGIN_WINDOW);
        String hash = accounts.get(current.id()).getPasswordHash();
        if (hash == null) {
            throw ApiException.conflict("PASSWORD_NOT_SET", "Use the password reset to set your first password.");
        }
        if (!passwords.matches(currentPassword, hash)) {
            audit.userFailure(current.id(), "PASSWORD_CHANGED", "BAD_CREDENTIALS");
            throw ApiException.badRequest("CURRENT_PASSWORD_INCORRECT", "Your current password is not correct.");
        }
        accounts.setPassword(current.id(), passwords.encode(newPassword), "PASSWORD_CHANGED");
        sessions.revokeAll(current.id(), current.sessionId(), "PASSWORD_CHANGED");
    }

    public Challenge requestEmailVerification(CurrentUser current, String email) {
        return otp.send(Purpose.EMAIL_VERIFICATION, normalizeEmail(email), () -> current.id().toString());
    }

    public User verifyEmail(CurrentUser current, UUID challengeId, String code) {
        Verified verified = otp.verify(challengeId, code, Purpose.EMAIL_VERIFICATION);
        if (!verified.payload().equals(current.id().toString())) {
            throw ApiException.badRequest("OTP_EXPIRED", "This code has expired. Ask for a new one.");
        }
        return accounts.confirmEmail(current.id(), verified.destination());
    }

    private Tokens openSession(User user) {
        requireActive(user);
        return sessions.open(user);
    }

    private void requireActive(User user) {
        if (!user.isActive()) {
            audit.userFailure(user.getId(), "LOGIN", "ACCOUNT_DISABLED");
            throw ApiException.forbidden("ACCOUNT_DISABLED", "This account has been deactivated. Contact the store.");
        }
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String write(RegistrationDetails details) {
        try {
            return json.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private RegistrationDetails read(String payload) {
        try {
            return json.readValue(payload, RegistrationDetails.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
