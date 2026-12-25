package com.supermarket.platform.user.api;

import com.supermarket.platform.user.domain.User;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record UserResponse(UUID id, String phone, @Nullable String fullName, @Nullable String email, boolean emailVerified,
                           boolean hasPassword, Set<String> roles, Set<String> permissions) {

    public static UserResponse of(User user) {
        return new UserResponse(user.getId(), user.getPhone(), user.getFullName(), user.getEmail(), user.isEmailVerified(),
                user.getPasswordHash() != null, user.roleCodes(), user.permissionCodes());
    }
}
