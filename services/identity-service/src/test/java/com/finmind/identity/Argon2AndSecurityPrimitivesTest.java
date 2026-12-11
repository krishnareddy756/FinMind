package com.finmind.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finmind.common.web.FinMindApiException;
import com.finmind.identity.config.AuthPolicyProperties;
import com.finmind.identity.security.CsrfOriginGuard;
import com.finmind.identity.security.PasswordPolicyService;
import com.finmind.identity.security.RsaSigningKeyManager;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;

class Argon2AndSecurityPrimitivesTest {

    @Test
    void argon2idUsesExactApprovedParametersAndBenchmarksCleanly() {
        PasswordPolicyService service = new PasswordPolicyService();
        long startNs = System.nanoTime();
        String hash = service.hash("StrongFinMind#2026!");
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        // Approved Gate 2 (OQ-17): Argon2id, m=19456 KiB (19 MiB), t=2 iterations, p=1
        assertThat(hash).startsWith("$argon2id$v=19$m=19456,t=2,p=1$");
        assertThat(service.matches("StrongFinMind#2026!", hash)).isTrue();
        assertThat(service.matches("WrongPassword#2026!", hash)).isFalse();
        assertThat(elapsedMs).isLessThan(5_000L);
    }

    @Test
    void passwordPolicyEnforcesLengthAndCharacterClasses() {
        PasswordPolicyService service = new PasswordPolicyService();

        // Valid 12-char password
        service.validateOrThrow("ValidPass#12", "password");

        // Too short (< 12)
        assertThatThrownBy(() -> service.validateOrThrow("Short#1a", "password"))
                .isInstanceOf(FinMindApiException.class)
                .hasMessageContaining("security policy");

        // Missing special character
        assertThatThrownBy(() -> service.validateOrThrow("ValidPass1234", "password"))
                .isInstanceOf(FinMindApiException.class);

        // Missing uppercase
        assertThatThrownBy(() -> service.validateOrThrow("validpass#123", "password"))
                .isInstanceOf(FinMindApiException.class);

        // Too long (> 128)
        String tooLong = "A1#" + "a".repeat(126);
        assertThatThrownBy(() -> service.validateOrThrow(tooLong, "password"))
                .isInstanceOf(FinMindApiException.class);
    }

    @Test
    void rsaKeyManagerRotatesKeysAndPublishesOnlyPublicJwks() {
        AuthPolicyProperties props = new AuthPolicyProperties();
        RsaSigningKeyManager manager = new RsaSigningKeyManager(props);

        String kid1 = manager.getActiveSigningKey().getKeyID();
        assertThat(kid1).isEqualTo("finmind-rs256-v1");

        manager.rotateKey("finmind-rs256-v2");
        assertThat(manager.getActiveSigningKey().getKeyID()).isEqualTo("finmind-rs256-v2");

        JWKSet publicSet = manager.getPublicJwkSet();
        assertThat(publicSet.getKeys()).hasSize(2);
        for (JWK jwk : publicSet.getKeys()) {
            assertThat(jwk.isPrivate()).isFalse();
            Map<String, Object> json = jwk.toJSONObject();
            assertThat(json).containsKeys("kty", "kid", "use", "alg", "n", "e");
            assertThat(json).doesNotContainKeys("d", "p", "q", "dp", "dq", "qi");
        }
    }

    @Test
    void csrfOriginGuardRequiresCustomHeaderAndAllowedOrigin() {
        AuthPolicyProperties props = new AuthPolicyProperties();
        props.setAllowedOrigins("http://localhost:5173,https://app.finmind.app");
        CsrfOriginGuard guard = new CsrfOriginGuard(props);

        MockHttpServletRequest validReq = new MockHttpServletRequest();
        validReq.addHeader(CsrfOriginGuard.X_REQUESTED_WITH_HEADER, "FinMind-SPA");
        validReq.addHeader(HttpHeaders.ORIGIN, "http://localhost:5173");
        guard.verifyCsrf(validReq);

        MockHttpServletRequest missingHeader = new MockHttpServletRequest();
        missingHeader.addHeader(HttpHeaders.ORIGIN, "http://localhost:5173");
        assertThatThrownBy(() -> guard.verifyCsrf(missingHeader))
                .isInstanceOf(FinMindApiException.class)
                .hasMessageContaining("X-Requested-With");

        MockHttpServletRequest evilOrigin = new MockHttpServletRequest();
        evilOrigin.addHeader(CsrfOriginGuard.X_REQUESTED_WITH_HEADER, "FinMind-SPA");
        evilOrigin.addHeader(HttpHeaders.ORIGIN, "https://evil.example.com");
        assertThatThrownBy(() -> guard.verifyCsrf(evilOrigin))
                .isInstanceOf(FinMindApiException.class)
                .hasMessageContaining("Origin");
    }
}
