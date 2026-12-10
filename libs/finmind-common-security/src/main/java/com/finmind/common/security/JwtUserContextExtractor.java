package com.finmind.common.security;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Extracts canonical user identity strictly from Spring Security verified JWT claims (BR-01).
 */
public final class JwtUserContextExtractor {

    private JwtUserContextExtractor() {}

    public static CurrentUserContext fromJwt(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            throw new IllegalArgumentException("Verified JWT must contain a non-empty sub claim");
        }
        UUID userId = UUID.fromString(jwt.getSubject());
        boolean emailVerified = Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"));
        String jti = jwt.getId();
        String scopeClaim = jwt.getClaimAsString("scope");
        Set<String> scopes = (scopeClaim == null || scopeClaim.isBlank())
                ? Set.of()
                : Arrays.stream(scopeClaim.split("\\s+"))
                        .filter(s -> !s.isBlank())
                        .collect(Collectors.toUnmodifiableSet());
        return new CurrentUserContext(userId, emailVerified, jti, scopes);
    }
}
