package com.finmind.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class SecurityUtilitiesTest {

    @Test
    void secretRedactorScrubsApiKeysBearersJwtsAndPasswords() {
        String raw = "Authorization: Bearer super.secret.token key=AIzaSyDummyKeyValue123456789012345 "
                + "password=MyP@ss123 refresh_token=tok_abc123 "
                + "jwt=eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signatureValue12345";

        String redacted = SecretRedactor.redact(raw);

        assertThat(redacted).doesNotContain("super.secret.token");
        assertThat(redacted).doesNotContain("AIzaSyDummyKeyValue123456789012345");
        assertThat(redacted).doesNotContain("MyP@ss123");
        assertThat(redacted).doesNotContain("tok_abc123");
        assertThat(redacted).doesNotContain("signatureValue12345");
        assertThat(redacted).contains("[REDACTED]");
    }

    @Test
    void jwtUserContextExtractorReadsSubAndScopes() {
        UUID userId = UUID.randomUUID();
        Jwt jwt = new Jwt(
                "token-val",
                Instant.now(),
                Instant.now().plusSeconds(600),
                Map.of("alg", "RS256"),
                Map.of("sub", userId.toString(), "jti", "jti-1", "email_verified", true, "scope", "user:read user:write"));

        CurrentUserContext ctx = JwtUserContextExtractor.fromJwt(jwt);
        assertThat(ctx.userId()).isEqualTo(userId);
        assertThat(ctx.emailVerified()).isTrue();
        assertThat(ctx.jti()).isEqualTo("jti-1");
        assertThat(ctx.scopes()).containsExactlyInAnyOrder("user:read", "user:write");
    }
}
