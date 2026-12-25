package com.supermarket.platform.common.web;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The signed-in user behind the current request. */
public record CurrentUser(UUID id, UUID sessionId, Set<String> authorities) {

    public static final String SESSION_CLAIM = "sid";

    public static CurrentUser get() {
        return find().orElseThrow(() -> new IllegalStateException("No signed-in user on this request"));
    }

    public static Optional<UUID> idIfPresent() {
        return find().map(CurrentUser::id);
    }

    private static Optional<CurrentUser> find() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken token)) {
            return Optional.empty();
        }
        return Optional.of(new CurrentUser(
                UUID.fromString(token.getToken().getSubject()),
                UUID.fromString(token.getToken().getClaimAsString(SESSION_CLAIM)),
                token.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toUnmodifiableSet())));
    }
}
