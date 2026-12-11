package com.finmind.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.finmind.common.security.HeaderSecurityConstants;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.redis.testcontainers.RedisContainer;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Live API Gateway security integration suite (ADR-007 / M2 Gate 1 & 2):
 * validates RS256 JWKS retrieval, caching, key rotation, issuer/audience/expiry checks,
 * live Redis 7 jti revocation, auth IP rate limiting, forged header stripping, and /internal/** blocking.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class GatewaySecurityAndJwksIT {

    @Container
    static RedisContainer redis = new RedisContainer("redis:7-alpine");

    private static HttpServer mockIdentityServer;
    private static RSAKey keyV1;
    private static RSAKey keyV2;
    private static RSAKey attackerKey;
    private static final AtomicReference<JWKSet> publishedJwks = new AtomicReference<>();

    @LocalServerPort
    private int port;

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    private WebTestClient webTestClient;

    @BeforeAll
    static void startMockIdentityAndJwksServer() throws Exception {
        keyV1 = generateRsa("gw-kid-v1");
        keyV2 = generateRsa("gw-kid-v2");
        attackerKey = generateRsa("attacker-kid");
        publishedJwks.set(new JWKSet(List.of(keyV1.toPublicJWK())));

        mockIdentityServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockIdentityServer.createContext("/.well-known/jwks.json", exchange -> {
            byte[] body = publishedJwks.get().toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockIdentityServer.createContext("/api/v1/me/profile", exchange -> {
            String forgedUserId = exchange.getRequestHeaders().getFirst("X-User-Id");
            String verifiedUserId = exchange.getRequestHeaders().getFirst("X-Verified-User-Id");
            String corrId = exchange.getRequestHeaders().getFirst(HeaderSecurityConstants.CORRELATION_ID_HEADER);
            String json = "{\"forgedHeaderPresent\":%s,\"verifiedUserId\":\"%s\",\"correlationId\":\"%s\"}"
                    .formatted(
                            forgedUserId != null,
                            verifiedUserId != null ? verifiedUserId : "",
                            corrId != null ? corrId : "");
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockIdentityServer.createContext("/api/v1/auth/login", exchange -> {
            byte[] body = "{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockIdentityServer.start();
    }

    @AfterAll
    static void stopServer() {
        if (mockIdentityServer != null) {
            mockIdentityServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        String baseUrl = "http://127.0.0.1:" + mockIdentityServer.getAddress().getPort();
        registry.add("IDENTITY_SERVICE_URL", () -> baseUrl);
        registry.add("IDENTITY_JWKS_URI", () -> baseUrl + "/.well-known/jwks.json");
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.data.redis.password", () -> "");
        registry.add("finmind.gateway.security.auth-rate-limit-per-minute", () -> "10");
    }

    @BeforeEach
    void setUp() {
        this.webTestClient =
                WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    @Test
    void enforcesMissingInvalidExpiredIssuerAudienceValidJwksRotationRevocationAndHeaderStripping() throws Exception {
        String userId = UUID.randomUUID().toString();
        String jti = UUID.randomUUID().toString();

        // 1. Missing credentials -> 401 UNAUTHORIZED RFC 9457
        webTestClient.get()
                .uri("/api/v1/me/profile")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("UNAUTHORIZED");

        // 2. Invalid signature (attacker key) -> 401
        String forgedSig = signJwt(attackerKey, userId, jti, "https://api.finmind.app", "finmind-api", Instant.now().plusSeconds(300));
        webTestClient.get()
                .uri("/api/v1/me/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + forgedSig)
                .exchange()
                .expectStatus().isUnauthorized();

        // 3. Expired token -> 401
        String expired = signJwt(keyV1, userId, jti, "https://api.finmind.app", "finmind-api", Instant.now().minusSeconds(120));
        webTestClient.get()
                .uri("/api/v1/me/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + expired)
                .exchange()
                .expectStatus().isUnauthorized();

        // 4. Wrong issuer -> 401
        String wrongIss = signJwt(keyV1, userId, jti, "https://evil.example.com", "finmind-api", Instant.now().plusSeconds(300));
        webTestClient.get()
                .uri("/api/v1/me/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongIss)
                .exchange()
                .expectStatus().isUnauthorized();

        // 5. Wrong audience -> 401
        String wrongAud = signJwt(keyV1, userId, jti, "https://api.finmind.app", "other-api", Instant.now().plusSeconds(300));
        webTestClient.get()
                .uri("/api/v1/me/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongAud)
                .exchange()
                .expectStatus().isUnauthorized();

        // 6. Valid RS256 token + forged X-User-Id header -> 200 OK, forged header STRIPPED, verified sub propagated!
        String validV1 = signJwt(keyV1, userId, jti, "https://api.finmind.app", "finmind-api", Instant.now().plusSeconds(300));
        webTestClient.get()
                .uri("/api/v1/me/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validV1)
                .header("X-User-Id", "attacker-spoofed-id")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.forgedHeaderPresent").isEqualTo(false)
                .jsonPath("$.verifiedUserId").isEqualTo(userId);

        // 7. Key Rotation: publish keyV2 alongside keyV1, send JWT signed with keyV2 -> Gateway refreshes JWKS & accepts!
        publishedJwks.set(new JWKSet(List.of(keyV2.toPublicJWK(), keyV1.toPublicJWK())));
        String validV2 = signJwt(keyV2, userId, UUID.randomUUID().toString(), "https://api.finmind.app", "finmind-api", Instant.now().plusSeconds(300));
        webTestClient.get()
                .uri("/api/v1/me/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validV2)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.verifiedUserId").isEqualTo(userId);

        // 8. Redis jti revocation: write id:rev:<jti> -> validV1 immediately rejected with 401 TOKEN_REVOKED!
        Boolean stored = redisTemplate.opsForValue().set("id:rev:" + jti, "1", Duration.ofMinutes(5)).block();
        assertThat(stored).isTrue();
        webTestClient.get()
                .uri("/api/v1/me/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validV1)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("TOKEN_REVOKED");

        // 9. /internal/** remains blocked with 403 even with a valid JWT
        webTestClient.get()
                .uri("/internal/v1/expenses/period-summary")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + validV2)
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("INTERNAL_ROUTE_FORBIDDEN");
    }

    @Test
    void authEndpointRateLimitEnforcesTenRequestsPerMinute() {
        String ip = "203.0.113.42";
        for (int i = 1; i <= 10; i++) {
            webTestClient.post()
                    .uri("/api/v1/auth/login")
                    .header("X-Forwarded-For", ip)
                    .exchange()
                    .expectStatus().isOk();
        }
        webTestClient.post()
                .uri("/api/v1/auth/login")
                .header("X-Forwarded-For", ip)
                .exchange()
                .expectStatus().isEqualTo(429)
                .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "60")
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("RATE_LIMIT_EXCEEDED");
    }

    private static RSAKey generateRsa(String kid) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair kp = gen.generateKeyPair();
        return new RSAKey.Builder((RSAPublicKey) kp.getPublic())
                .privateKey(kp.getPrivate())
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .keyID(kid)
                .build();
    }

    private static String signJwt(
            RSAKey signingKey, String sub, String jti, String iss, String aud, Instant exp) throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(signingKey.getKeyID())
                .type(JOSEObjectType.JWT)
                .build();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(iss)
                .subject(sub)
                .audience(List.of(aud))
                .jwtID(jti)
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(exp))
                .claim("email_verified", true)
                .claim("scope", "user")
                .build();
        SignedJWT jwt = new SignedJWT(header, claims);
        jwt.sign(new RSASSASigner(signingKey));
        return jwt.serialize();
    }
}
