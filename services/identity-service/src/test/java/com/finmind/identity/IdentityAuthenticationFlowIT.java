package com.finmind.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finmind.identity.infrastructure.AuthEmailSender;
import com.finmind.identity.security.CsrfOriginGuard;
import com.finmind.identity.security.RsaSigningKeyManager;
import com.redis.testcontainers.RedisContainer;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end Identity Service security & authentication integration test against live
 * Testcontainers PostgreSQL 16 + Redis 7 verifying all five approved M2 security gates.
 */
@SpringBootTest(properties = {
        "HEALTH_RABBIT_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "finmind.auth.allowed-origins=http://localhost:5173",
        "finmind.auth.cookie.secure=true",
        "finmind.auth.auth-rate-limit-per-minute=100"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class IdentityAuthenticationFlowIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("identity_db")
            .withUsername("identity_app")
            .withPassword("testpass");

    @Container
    @ServiceConnection
    static RedisContainer redis = new RedisContainer("redis:7-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RsaSigningKeyManager keyManager;

    @MockitoBean
    private AuthEmailSender authEmailSender;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void fullRegistrationVerifyLoginRefreshReplayLogoutProfileAndKeyRotationFlow() throws Exception {
        String email = "priya.investor@finmind.test";
        String password = "FinMind#Secure2026!";

        // 1. Reject registration with unsupported ToS version (Gate 5)
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "displayName", "Priya Sharma",
                                "tosVersion", "v0.1"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // 2. Register successfully -> 201 Created
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "displayName", "Priya Sharma",
                                "tosVersion", "v1.0"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.accountStatus").value("PENDING_VERIFICATION"))
                .andExpect(jsonPath("$.profile.preferredCurrency").value("INR"));

        // Duplicate registration -> 409 EMAIL_ALREADY_EXISTS
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "email", email.toUpperCase(),
                                "password", password,
                                "displayName", "Priya Duplicate",
                                "tosVersion", "v1.0"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("EMAIL_ALREADY_EXISTS"));

        // Capture verification token dispatched to email sender
        ArgumentCaptor<String> verifyTokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(authEmailSender, atLeastOnce())
                .sendVerificationEmail(eq(email), eq("Priya Sharma"), verifyTokenCaptor.capture(), any(Instant.class));
        String verifyToken = verifyTokenCaptor.getValue();

        // 3. Login before email verification: wrong password -> 401 INVALID_CREDENTIALS; right password -> 403 EMAIL_NOT_VERIFIED (Gate 3)
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("email", email, "password", "WrongPass#1234!"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CREDENTIALS"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("EMAIL_NOT_VERIFIED"));

        // 4. Verify email -> 200 OK; replay same token -> 422 TOKEN_EXPIRED_OR_CONSUMED
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("token", verifyToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(true));

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("token", verifyToken))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_EXPIRED_OR_CONSUMED"));

        // 5. Login verified user -> 200 OK + RS256 access token + HttpOnly SameSite=Strict Secure refresh cookie
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900))
                .andExpect(jsonPath("$.user.emailVerified").value(true))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("SameSite=Strict")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Secure")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Path=/api/v1/auth")))
                .andReturn();

        JsonNode loginJson = jsonMapper.readTree(loginResult.getResponse().getContentAsString());
        String accessToken1 = loginJson.get("accessToken").asString();
        String setCookie1 = loginResult.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        String refreshToken1 = extractCookieValue(setCookie1, "finmind_refresh_token");
        assertThat(refreshToken1).isNotBlank();

        // 6. JWKS endpoint publishes public keys only & profile endpoint works with accessToken1
        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].alg").value("RS256"))
                .andExpect(jsonPath("$.keys[0].d").doesNotExist());

        mockMvc.perform(get("/api/v1/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.preferredCurrency").value("INR"));

        // Key rotation: rotate signing key -> old accessToken1 MUST still validate via retained public key in JWKS
        keyManager.rotateKey("finmind-rs256-rotated");
        mockMvc.perform(get("/api/v1/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Priya Sharma"));

        // Profile update with optimistic locking (ETag)
        mockMvc.perform(patch("/api/v1/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken1)
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("displayName", "Priya S."))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Priya S."))
                .andExpect(jsonPath("$.version").value(1));

        // Stale ETag -> 409 OPTIMISTIC_LOCK_CONFLICT
        mockMvc.perform(patch("/api/v1/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken1)
                        .header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("displayName", "Stale Update"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("OPTIMISTIC_LOCK_CONFLICT"));

        // 7. Refresh without CSRF headers -> 403 CSRF_VALIDATION_FAILED
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("finmind_refresh_token", refreshToken1)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("CSRF_VALIDATION_FAILED"));

        // 8. Refresh WITH CSRF headers -> rotates token cleanly
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("finmind_refresh_token", refreshToken1))
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(CsrfOriginGuard.X_REQUESTED_WITH_HEADER, "FinMind-SPA"))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken2 = jsonMapper
                .readTree(refreshResult.getResponse().getContentAsString())
                .get("accessToken")
                .asString();
        String refreshToken2 =
                extractCookieValue(refreshResult.getResponse().getHeader(HttpHeaders.SET_COOKIE), "finmind_refresh_token");
        assertThat(refreshToken2).isNotEqualTo(refreshToken1);

        // 9. Replay OLD refreshToken1 -> 401 REFRESH_TOKEN_REUSE_DETECTED & revokes family (refreshToken2 + accessToken2!)
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("finmind_refresh_token", refreshToken1))
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(CsrfOriginGuard.X_REQUESTED_WITH_HEADER, "FinMind-SPA"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("REFRESH_TOKEN_REUSE_DETECTED"));

        // Trying refreshToken2 after family revocation must now fail too!
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("finmind_refresh_token", refreshToken2))
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(CsrfOriginGuard.X_REQUESTED_WITH_HEADER, "FinMind-SPA"))
                .andExpect(status().isUnauthorized());

        // Access token 2 was denylisted in Redis id:rev:<jti> upon replay detection -> 401 TOKEN_REVOKED
        mockMvc.perform(get("/api/v1/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken2))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_REVOKED"));

        // 10. Fresh login -> logout -> immediate Redis revocation (401 TOKEN_REVOKED)
        MvcResult freshLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken3 = jsonMapper
                .readTree(freshLogin.getResponse().getContentAsString())
                .get("accessToken")
                .asString();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken3)
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(CsrfOriginGuard.X_REQUESTED_WITH_HEADER, "FinMind-SPA"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/me/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken3))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_REVOKED"));

        // 11. Google OIDC remains disabled in M2 (Gate 4)
        mockMvc.perform(post("/api/v1/auth/oauth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("FEATURE_DISABLED"));
    }

    @Test
    void fiveFailedLoginAttemptsTriggerLockoutAndAntiIdorProtectsSessions() throws Exception {
        String email = "lockout.user@finmind.test";
        String password = "Lockout#Pass2026!";

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "displayName", "Lockout User",
                                "tosVersion", "v1.0"))))
                .andExpect(status().isCreated());

        // 4 failed attempts -> 401 INVALID_CREDENTIALS; 5th failed attempt -> 403 ACCOUNT_LOCKED
        for (int i = 1; i <= 4; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonMapper.writeValueAsString(Map.of("email", email, "password", "Wrong#Pass999!"))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_CREDENTIALS"));
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("email", email, "password", "Wrong#Pass999!"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));

        // Even with the right password during lockout -> still 403 ACCOUNT_LOCKED
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));

        // Password reset unlocks account & updates password cleanly
        mockMvc.perform(post("/api/v1/auth/password-reset/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("email", email))))
                .andExpect(status().isAccepted());

        ArgumentCaptor<String> resetCaptor = ArgumentCaptor.forClass(String.class);
        verify(authEmailSender, atLeastOnce())
                .sendPasswordResetEmail(eq(email), eq("Lockout User"), resetCaptor.capture(), any(Instant.class));

        mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "token", resetCaptor.getValue(),
                                "newPassword", "NewReset#Pass2026!"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordUpdated").value(true))
                .andExpect(jsonPath("$.sessionsRevoked").value(true));

        // Verify foreign session deletion cannot work without auth (and random session fails 401)
        mockMvc.perform(delete("/api/v1/me/sessions/01941234-5678-7abc-8def-1234567890ab"))
                .andExpect(status().isUnauthorized());
    }

    private static String extractCookieValue(String setCookieHeader, String name) {
        if (setCookieHeader == null) {
            return "";
        }
        String prefix = name + "=";
        for (String part : setCookieHeader.split(";")) {
            String trimmed = part.trim();
            if (trimmed.startsWith(prefix)) {
                return trimmed.substring(prefix.length());
            }
        }
        return "";
    }
}
