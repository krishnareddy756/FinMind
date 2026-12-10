package com.finmind.common.security;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Authenticated user context derived exclusively from a verified asymmetric JWT (ADR-007, BR-01).
 */
public record CurrentUserContext(
        UUID userId,
        boolean emailVerified,
        String jti,
        Set<String> scopes) {

    public CurrentUserContext {
        Objects.requireNonNull(userId, "userId must not be null");
        scopes = scopes == null ? Set.of() : Collections.unmodifiableSet(Set.copyOf(scopes));
    }
}
