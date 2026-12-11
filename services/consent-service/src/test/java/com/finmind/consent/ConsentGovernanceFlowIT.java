package com.finmind.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finmind.consent.config.ConsentPolicyProperties;
import com.finmind.consent.domain.OutboxEventEntity;
import com.finmind.consent.repository.OutboxEventRepository;
import com.finmind.consent.security.ConsentSecurityConfig;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end Consent Governance & Security Isolation integration test against live PostgreSQL 16 (Testcontainers)
 * using real RS256 signed JWTs (ADR-007).
 */
@SpringBootTest(properties = {
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "finmind.outbox.relay-enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "INDMONEY_GATE_ENABLED=false"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ConsentGovernanceFlowIT {

    private static final RSAKey TEST_RSA_KEY;

    static {
        try {
            TEST_RSA_KEY = new RSAKeyGenerator(2048).keyID("test-consent-rs256").generate();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("consent_audit_db")
            .withUsername("consent_app")
            .withPassword("testpass");

    @TestConfiguration
    static class TestJwtDecoderConfig {
        @Bean
        @Primary
        JwtDecoder testRs256JwtDecoder(ConsentPolicyProperties properties) throws Exception {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TEST_RSA_KEY.toRSAPublicKey())
                    .build();
            decoder.setJwtValidator(ConsentSecurityConfig.buildValidators(properties));
            return decoder;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void enforcesVerifiedEmailReadOnlyScopesIdempotencyUserIsolationGateAndRevocationOutbox() throws Exception {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String unverifiedJwt = mintJwt(userA, false);
        String verifiedUserAJwt = mintJwt(userA, true);
        String verifiedUserBJwt = mintJwt(userB, true);

        String validBody =
                """
                {
                  "providerCode": "INDMONEY_MCP",
                  "purpose": "PORTFOLIO_READ_ONLY",
                  "consentVersion": "v1.0",
                  "requestedScopes": ["portfolio:read", "market:read"]
                }
                """;

        // 1. Unverified email rejected with 403 EMAIL_NOT_VERIFIED (M2 Gate 3 / OQ-19)
        mockMvc.perform(post("/api/v1/consents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unverifiedJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("EMAIL_NOT_VERIFIED"));

        // 2. Write scope insights:write rejected with 403 SCOPE_VIOLATION_WRITE_FORBIDDEN (BR-02 / MCP-03)
        mockMvc.perform(post("/api/v1/consents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserAJwt)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "providerCode": "INDMONEY_MCP",
                                  "purpose": "PORTFOLIO_READ_ONLY",
                                  "consentVersion": "v1.0",
                                  "requestedScopes": ["portfolio:read", "insights:write"]
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("SCOPE_VIOLATION_WRITE_FORBIDDEN"));

        // 3. Grant consent with mandatory Idempotency-Key (201 Created)
        UUID idemKey = UUID.randomUUID();
        MvcResult createdResult = mockMvc.perform(post("/api/v1/consents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserAJwt)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.providerCode").value("INDMONEY_MCP"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.grantedScopes.length()").value(2))
                .andReturn();

        UUID consentId = UUID.fromString(
                jsonMapper.readTree(createdResult.getResponse().getContentAsString()).get("id").asString());

        // 4. Same Idempotency-Key + same payload returns same consent idempotently
        mockMvc.perform(post("/api/v1/consents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserAJwt)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(consentId.toString()));

        // 5. Same Idempotency-Key + different payload returns 409 IDEMPOTENCY_KEY_CONFLICT
        mockMvc.perform(post("/api/v1/consents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserAJwt)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "providerCode": "INDMONEY_MCP",
                                  "purpose": "PORTFOLIO_READ_ONLY",
                                  "consentVersion": "v1.0",
                                  "requestedScopes": ["portfolio:read"]
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_CONFLICT"));

        // 6. Cross-user IDOR isolation: User B cannot see or revoke User A's consent (BR-01 / AC-02)
        mockMvc.perform(get("/api/v1/consents").header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserBJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(delete("/api/v1/consents/" + consentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserBJwt))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        // 7. Provider gate (DEC-14): INDmoney stays GATED_PENDING_APPROVAL and /initiate returns 503
        mockMvc.perform(get("/api/v1/connections").header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].providerCode").value("INDMONEY_MCP"))
                .andExpect(jsonPath("$.items[0].providerGateStatus").value("GATED_PENDING_APPROVAL"))
                .andExpect(jsonPath("$.items[0].status").value("DISCONNECTED"));

        mockMvc.perform(post("/api/v1/connections/indmoney/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserAJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consentRecordId\":\"" + consentId + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("PROVIDER_NOT_APPROVED_GATED"));

        // 8. User A revokes consent -> REVOKED + immutable history + consent.revoked.v1 outbox (PENDING_OQ_38_POLICY)
        mockMvc.perform(delete("/api/v1/consents/" + consentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consentId").value(consentId.toString()))
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.tokenPurged").value(true))
                .andExpect(jsonPath("$.cleanupPolicyRef").value("OQ-38"));

        // 9. History contains both GRANTED and REVOKED_BY_USER entries
        mockMvc.perform(get("/api/v1/consents/history")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + verifiedUserAJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].eventAction").value("REVOKED_BY_USER"))
                .andExpect(jsonPath("$.items[1].eventAction").value("GRANTED"));

        // 10. Outbox contains consent.revoked.v1 (without silently deciding OQ-38) plus audit.event.v1 records
        List<OutboxEventEntity> outbox = outboxEventRepository.findByAggregateIdOrderByCreatedAtAsc(consentId);
        assertThat(outbox).hasSize(3);
        OutboxEventEntity revokedEvent = outbox.stream()
                .filter(e -> "consent.revoked.v1".equals(e.getEventType()))
                .findFirst()
                .orElseThrow();
        assertThat(revokedEvent.getStatus()).isEqualTo("PENDING");
        JsonNode envelope = jsonMapper.readTree(revokedEvent.getPayload());
        assertThat(envelope.get("producer").asString()).isEqualTo("consent-service");
        assertThat(envelope.get("payload").get("cleanupAction").asString()).isEqualTo("PENDING_OQ_38_POLICY");
        assertThat(outbox.stream().filter(e -> "audit.event.v1".equals(e.getEventType())).count()).isEqualTo(2);
    }

    private static String mintJwt(UUID userId, boolean emailVerified) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer("https://api.finmind.app")
                .audience("finmind-api")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .claim("email_verified", emailVerified)
                .claim("scope", "user:read user:write")
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(TEST_RSA_KEY.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(TEST_RSA_KEY.toPrivateKey()));
        return jwt.serialize();
    }
}
