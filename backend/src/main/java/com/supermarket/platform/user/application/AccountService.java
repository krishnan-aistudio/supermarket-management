package com.supermarket.platform.user.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.user.domain.Role;
import com.supermarket.platform.user.domain.RoleRepository;
import com.supermarket.platform.user.domain.User;
import com.supermarket.platform.user.domain.UserRepository;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates accounts and changes the details that belong to the account itself. */
@Service
public class AccountService {

    /** What a new customer typed on the sign-up form. The password is already hashed. */
    public record RegistrationDetails(String fullName, String email, String passwordHash) {
    }

    private final UserRepository users;
    private final RoleRepository roles;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    AccountService(UserRepository users, RoleRepository roles, AuditService audit,
                   ApplicationEventPublisher events, Clock clock) {
        this.users = users;
        this.roles = roles;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public User get(UUID id) {
        return users.findWithRolesById(id).orElseThrow(() -> ApiException.notFound("Account not found."));
    }

    @Transactional(readOnly = true)
    public Optional<User> findByPhone(String phone) {
        return users.findWithRolesByPhone(phone);
    }

    @Transactional(readOnly = true)
    public Optional<User> findByVerifiedEmail(String email) {
        return users.findWithRolesByEmailAndEmailVerifiedAtIsNotNull(email);
    }

    /** Call only once the caller has proved that the phone number is theirs. */
    @Transactional
    public User createCustomer(String phone, RegistrationDetails details) {
        User user = new User(phone, details.fullName());
        if (details.email() != null) {
            user.setUnverifiedEmail(details.email());
        }
        user.setPasswordHash(details.passwordHash());
        user.getRoles().addAll(roles.findByCodeIn(List.of(Role.CUSTOMER)));
        users.saveAndFlush(user);
        events.publishEvent(new CustomerAccountCreated(user.getId()));
        audit.userSuccess(user.getId(), "ACCOUNT_CREATED");
        return user;
    }

    @Transactional
    public User rename(UUID id, String fullName) {
        User user = get(id);
        user.setFullName(fullName);
        return user;
    }

    @Transactional
    public User confirmEmail(UUID id, String email) {
        User user = get(id);
        if (!(user.isEmailVerified() && email.equals(user.getEmail()))) {
            if (users.existsByEmailAndEmailVerifiedAtIsNotNull(email)) {
                throw ApiException.conflict("EMAIL_IN_USE", "This email belongs to another account.");
            }
            user.setVerifiedEmail(email, clock.instant());
            audit.userSuccess(id, "EMAIL_VERIFIED");
        }
        return user;
    }

    @Transactional
    public void setPassword(UUID id, String passwordHash, String auditAction) {
        get(id).setPasswordHash(passwordHash);
        audit.userSuccess(id, auditAction);
    }

    @Transactional
    public void recordLogin(UUID id) {
        get(id).setLastLoginAt(clock.instant());
        audit.userSuccess(id, "LOGIN");
    }
}
