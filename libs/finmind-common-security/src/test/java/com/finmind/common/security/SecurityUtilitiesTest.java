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
    void secretRedactorScrubsCompleteArgon2idPhcHashStrings() {
        String raw = "AuthIdentityEntity{passwordHash=$argon2id$v=19$m=19456,t=2,p=1$CLiWOD1CN0ZBmK8Fo0AFJg$R0iJqImTlhdxNLd3uHwfDnjtRe3UvgQduu+BnnHlAoE, updatedAt=2026-12-10T17:49:54Z}";

        String redacted = SecretRedactor.redact(raw);

        assertThat(redacted).doesNotContain("argon2id");
        assertThat(redacted).doesNotContain("t=2,p=1");
        assertThat(redacted).doesNotContain("CLiWOD1CN0ZBmK8Fo0AFJg");
        assertThat(redacted).doesNotContain("R0iJqImTlhdxNLd3uHwfDnjtRe3UvgQduu+BnnHlAoE");
        assertThat(redacted).contains("passwordHash=[REDACTED]");
        assertThat(redacted).contains("updatedAt=2026-12-10T17:49:54Z");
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
