package com.supermarket.platform.staff.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.auth.application.SessionService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.validation.PhoneNumbers;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.user.domain.Role;
import com.supermarket.platform.user.domain.RoleRepository;
import com.supermarket.platform.user.domain.User;
import com.supermarket.platform.user.domain.UserRepository;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff accounts. Two rules stop anyone from raising their own access: nobody can act on themselves,
 * and nobody can grant a role, or touch a person, with a permission they do not hold themselves.
 */
@Service
public class StaffService {

    private static final String ENTITY = "USER";

    private final UserRepository users;
    private final RoleRepository roles;
    private final SessionService sessions;
    private final AuditService audit;
    private final PhoneNumbers phoneNumbers;

    StaffService(UserRepository users, RoleRepository roles, SessionService sessions, AuditService audit,
                 PhoneNumbers phoneNumbers) {
        this.users = users;
        this.roles = roles;
        this.sessions = sessions;
        this.audit = audit;
        this.phoneNumbers = phoneNumbers;
    }

    @Transactional(readOnly = true)
    public List<Role> staffRoles() {
        return roles.findAllByOrderById().stream().filter(Role::isStaff).toList();
    }

    @Transactional(readOnly = true)
    public Page<User> search(String role, User.Status status, String text, Pageable pageable) {
        String pattern = text == null || text.isBlank() ? null
                : "%" + text.trim().toLowerCase(Locale.ROOT).replaceAll("([\\\\%_])", "\\\\$1") + "%";
        Page<User> page = users.searchStaff(role, status, pattern, pageable);
        page.forEach(User::permissionCodes); // Loads the roles, in batches, before the transaction ends.
        return page;
    }

    @Transactional(readOnly = true)
    public User get(UUID id) {
        return users.findWithRolesById(id).filter(User::isStaff)
                .orElseThrow(() -> ApiException.notFound("Staff member not found."));
    }

    /**
     * Adds a staff member, or gives staff roles to someone who already shops here.
     * No password is set: they choose their own through the password reset, which proves the phone is theirs.
     */
    @Transactional
    public User create(String phone, String fullName, Set<String> roleCodes) {
        List<Role> granted = grantable(roleCodes);
        String normalized = phoneNumbers.normalize(phone);
        User user = users.findWithRolesByPhone(normalized).orElse(null);
        if (user == null) {
            user = new User(normalized, fullName);
        } else if (user.isStaff()) {
            throw ApiException.conflict("PHONE_IN_USE", "A staff member already has this number.");
        } else if (!user.isActive()) {
            throw ApiException.conflict("ACCOUNT_DISABLED", "This number belongs to a deactivated customer account.");
        }
        user.replaceStaffRoles(granted);
        users.saveAndFlush(user);
        // Their open customer sessions were made without the checks that staff accounts need.
        sessions.revokeAll(user.getId(), null, "ROLES_CHANGED");
        audit.success("STAFF_CREATED", ENTITY, user.getId(), Map.of("roles", user.roleCodes()));
        return user;
    }

    /** A null field is left as it is. */
    @Transactional
    public User update(UUID id, String fullName, String phone) {
        User user = manageable(id);
        if (fullName != null) {
            user.setFullName(fullName);
        }
        if (phone != null) {
            String normalized = phoneNumbers.normalize(phone);
            if (!normalized.equals(user.getPhone())) {
                if (users.existsByPhone(normalized)) {
                    throw ApiException.conflict("PHONE_IN_USE", "Another account already has this number.");
                }
                user.setPhone(normalized);
                sessions.revokeAll(id, null, "PHONE_CHANGED");
            }
        }
        audit.success("STAFF_UPDATED", ENTITY, id,
                Map.of("nameChanged", fullName != null, "phoneChanged", phone != null));
        return user;
    }

    @Transactional
    public User changeRoles(UUID id, Set<String> roleCodes) {
        User user = manageable(id);
        Set<String> before = user.roleCodes();
        user.replaceStaffRoles(grantable(roleCodes));
        sessions.revokeAll(id, null, "ROLES_CHANGED");
        audit.success("STAFF_ROLES_CHANGED", ENTITY, id, Map.of("before", before, "after", user.roleCodes()));
        return user;
    }

    @Transactional
    public User setActive(UUID id, boolean active) {
        User user = manageable(id);
        user.setStatus(active ? User.Status.ACTIVE : User.Status.DISABLED);
        if (!active) {
            sessions.revokeAll(id, null, "ACCOUNT_DISABLED");
        }
        audit.success(active ? "STAFF_ACTIVATED" : "STAFF_DEACTIVATED", ENTITY, id, Map.of());
        return user;
    }

    private User manageable(UUID id) {
        User user = get(id);
        CurrentUser actor = CurrentUser.get();
        if (actor.id().equals(id)) {
            throw ApiException.forbidden("CANNOT_MANAGE_SELF", "Ask another administrator to change your account.");
        }
        requireHeld(actor, user.getRoles().stream().filter(Role::isStaff).toList());
        return user;
    }

    private List<Role> grantable(Set<String> codes) {
        List<Role> found = roles.findByCodeIn(codes);
        if (found.size() != codes.size() || !found.stream().allMatch(Role::isStaff)) {
            throw ApiException.badRequest("UNKNOWN_ROLE", "One of the roles does not exist.");
        }
        requireHeld(CurrentUser.get(), found);
        return found;
    }

    private static void requireHeld(CurrentUser actor, Collection<Role> wanted) {
        boolean holdsAll = wanted.stream().flatMap(role -> role.getPermissions().stream())
                .allMatch(permission -> actor.authorities().contains(permission.getCode()));
        if (!holdsAll) {
            throw ApiException.forbidden("ROLE_ABOVE_YOURS", "This needs someone with more access than you have.");
        }
    }
}
