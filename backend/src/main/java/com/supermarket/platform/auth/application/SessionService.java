package com.supermarket.platform.auth.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.auth.domain.AuthSession;
import com.supermarket.platform.auth.domain.AuthSessionRepository;
import com.supermarket.platform.auth.domain.RefreshToken;
import com.supermarket.platform.auth.domain.RefreshTokenRepository;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.web.ClientInfo;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.user.application.AccountService;
import com.supermarket.platform.user.domain.User;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Opens, renews and revokes sessions, and issues the tokens that belong to them. */
@Service
public class SessionService {

    public record Tokens(User user, String accessToken, Instant accessTokenExpiresAt,
                         String refreshToken, Instant sessionExpiresAt) {
    }

    private static final Duration KEEP_EXPIRED = Duration.ofDays(30);

    private final AuthSessionRepository sessions;
    private final RefreshTokenRepository refreshTokens;
    private final AccountService accounts;
    private final AuditService audit;
    private final JwtEncoder jwtEncoder;
    private final AuthProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    SessionService(AuthSessionRepository sessions, RefreshTokenRepository refreshTokens, AccountService accounts,
                   AuditService audit, JwtEncoder jwtEncoder, AuthProperties properties, Clock clock) {
        this.sessions = sessions;
        this.refreshTokens = refreshTokens;
        this.accounts = accounts;
        this.audit = audit;
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public Tokens open(User user) {
        Instant now = clock.instant();
        ClientInfo client = ClientInfo.current();
        AuthSession session = sessions.save(new AuthSession(
                user.getId(), now, now.plus(ttlFor(user)), client.ipAddress(), client.userAgent()));
        accounts.recordLogin(user.getId());
        return issue(user, session, now);
    }

    /** Swaps a refresh token for a new pair. A stolen token that turns up later ends the session. */
    @Transactional(noRollbackFor = ApiException.class)
    public Tokens refresh(String rawToken) {
        Instant now = clock.instant();
        RefreshToken token = refreshTokens.findByTokenHash(sha256(rawToken)).orElseThrow(SessionService::ended);
        AuthSession session = sessions.findById(token.getSessionId()).orElseThrow(SessionService::ended);
        if (!session.isLive(now)) {
            throw ended();
        }
        User user = accounts.get(session.getUserId());
        if (!user.isActive()) {
            throw ended();
        }
        if (token.getUsedAt() == null) {
            token.markUsed(now);
        } else if (token.getUsedAt().plus(properties.session().reuseGrace()).isBefore(now)) {
            sessions.revoke(session.getId(), "TOKEN_REUSE", now);
            audit.userFailure(user.getId(), "TOKEN_REFRESH", "TOKEN_REUSE");
            throw ended();
        }
        if (user.mayLoginWithOtpAlone()) {
            session.extendTo(now.plus(properties.session().slidingTtl()));
        }
        return issue(user, session, now);
    }

    @Transactional
    public void logout(CurrentUser current) {
        sessions.revoke(current.sessionId(), "LOGOUT", clock.instant());
        audit.userSuccess(current.id(), "LOGOUT");
    }

    /** Ends a user's sessions on every device, apart from {@code except} when it is given. */
    @Transactional
    public void revokeAll(UUID userId, UUID except, String reason) {
        sessions.revokeAll(userId, except, reason, clock.instant());
    }

    @Scheduled(cron = "${app.auth.session.cleanup-cron:0 30 3 * * *}", zone = "Asia/Kolkata")
    @Transactional
    public void deleteOldSessions() {
        sessions.deleteExpiredBefore(clock.instant().minus(KEEP_EXPIRED));
    }

    private Tokens issue(User user, AuthSession session, Instant now) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        refreshTokens.save(new RefreshToken(session.getId(), sha256(refreshToken), now));

        Instant accessExpiry = now.plus(properties.jwt().accessTokenTtl());
        if (accessExpiry.isAfter(session.getExpiresAt())) {
            accessExpiry = session.getExpiresAt();
        }
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.jwt().issuer())
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(accessExpiry)
                .claim(CurrentUser.SESSION_CLAIM, session.getId().toString())
                .claim("permissions", user.permissionCodes())
                .build();
        String accessToken = jwtEncoder.encode(
                JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new Tokens(user, accessToken, accessExpiry, refreshToken, session.getExpiresAt());
    }

    private Duration ttlFor(User user) {
        return user.mayLoginWithOtpAlone() ? properties.session().slidingTtl() : properties.session().backOfficeTtl();
    }

    private static ApiException ended() {
        return ApiException.unauthorized("SESSION_ENDED", "Please sign in again.");
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
