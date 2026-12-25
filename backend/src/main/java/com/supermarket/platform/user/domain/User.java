package com.supermarket.platform.user.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/** Anyone who can sign in. What they may do comes only from their roles. */
@Entity
@Table(name = "users")
public class User extends AuditedEntity {

    public enum Status { ACTIVE, DISABLED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String phone;
    private String fullName;
    private String email;
    private Instant emailVerifiedAt;
    private String passwordHash;
    @Enumerated(EnumType.STRING)
    private Status status = Status.ACTIVE;
    private Instant lastLoginAt;

    @ManyToMany
    @JoinTable(name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id"), inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles = new HashSet<>();

    protected User() {
    }

    public User(String phone, String fullName) {
        this.phone = phone;
        this.fullName = fullName;
    }

    public UUID getId() {
        return id;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    /** Records an address the user has only typed in. It cannot be used to sign in until it is verified. */
    public void setUnverifiedEmail(String email) {
        this.email = email;
        this.emailVerifiedAt = null;
    }

    public void setVerifiedEmail(String email, Instant verifiedAt) {
        this.email = email;
        this.emailVerifiedAt = verifiedAt;
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public void setLastLoginAt(Instant lastLoginAt) {
        this.lastLoginAt = lastLoginAt;
    }

    public Set<Role> getRoles() {
        return roles;
    }

    /** Replaces the staff roles and leaves the customer role, if any, as it was. */
    public void replaceStaffRoles(Collection<Role> staffRoles) {
        roles.removeIf(role -> role.isStaff() && !staffRoles.contains(role));
        roles.addAll(staffRoles);
    }

    public Set<String> roleCodes() {
        return roles.stream().map(Role::getCode).collect(Collectors.toCollection(TreeSet::new));
    }

    public Set<String> permissionCodes() {
        return roles.stream().flatMap(role -> role.getPermissions().stream()).map(Permission::getCode)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    public boolean isStaff() {
        return roles.stream().anyMatch(Role::isStaff);
    }

    /** One role that forbids OTP-only sign-in is enough to forbid it for the user. */
    public boolean mayLoginWithOtpAlone() {
        return !roles.isEmpty() && roles.stream().allMatch(Role::isOtpLoginAllowed);
    }

    public boolean needsSecondFactor() {
        return roles.stream().anyMatch(Role::isSecondFactorRequired);
    }
}
