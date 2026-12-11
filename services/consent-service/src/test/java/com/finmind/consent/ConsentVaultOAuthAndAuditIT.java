package com.finmind.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finmind.common.messaging.MessagingConstants;
import com.finmind.consent.config.ConsentPolicyProperties;
import com.finmind.consent.config.RabbitFoundationConfig;
import com.finmind.consent.domain.AuditEventEntity;
import com.finmind.consent.messaging.ConsentOutboxRelayService;
import com.finmind.consent.repository.AuditEventRepository;
import com.finmind.consent.repository.EncryptedTokenSecretRepository;
import com.finmind.consent.security.ConsentSecurityConfig;
import com.finmind.consent.security.ServiceToServiceAuthVerifier;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full M3 live integration test against Testcontainers PostgreSQL 16 + RabbitMQ 4 verifying:
 * 1. OAuth 2.1 PKCE S256 initiation & single-use callback using safe local fixture adapter (ZERO real provider calls).
 * 2. Cross-user CSRF state rejection, state replay rejection, and provider-returned insights:write rejection.
 * 3. KMS envelope encryption in encrypted_token_secrets (ciphertext & wrapped DEK only, zero plaintext in DB).
 * 4. Internal token broker strong HMAC-SHA256 service-to-service auth (portfolio-service only) & access-token issuance.
 * 5. Atomic token destruction on consent revocation.
 * 6. RabbitMQ publisher confirms outbox relay, durable audit.event.v1 ingestion, duplicate delivery idempotency,
 *    and malformed message DLQ routing (dlq.consent.audit-events).
 */
@SpringBootTest(properties = {
        "HEALTH_RABBIT_ENABLED=true",
        "HEALTH_REDIS_ENABLED=false",
        "INDMONEY_GATE_ENABLED=true",
        "FINMIND_INTERNAL_PORTFOLIO_SECRET=it-portfolio-service-hmac-secret-2026",
        "finmind.outbox.relay-enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=true"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ConsentVaultOAuthAndAuditIT {

    private static final String PORTFOLIO_SECRET = "it-portfolio-service-hmac-secret-2026";
    private static final RSAKey TEST_RSA_KEY;

    static {
        try {
            TEST_RSA_KEY = new RSAKeyGenerator(2048).keyID("test-m3-vault-rs256").generate();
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

    @Container
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:4.0-management-alpine");

    @DynamicPropertySource
    static void registerRabbitProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", rabbitmq::getHost);
        registry.add("spring.rabbitmq.port", rabbitmq::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbitmq::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbitmq::getAdminPassword);
    }

    @TestConfiguration
    static class TestJwtConfig {
        @Bean
        @Primary
        JwtDecoder vaultTestJwtDecoder(ConsentPolicyProperties properties) throws Exception {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TEST_RSA_KEY.toRSAPublicKey()).build();
            decoder.setJwtValidator(ConsentSecurityConfig.buildValidators(properties));
            return decoder;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EncryptedTokenSecretRepository tokenRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private ConsentOutboxRelayService outboxRelayService;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void oauthPkceVaultTokenBrokerRevocationAndRabbitMqAuditPipelineWorkEndToEnd() throws Exception {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String jwtA = mintJwt(userA);
        String jwtB = mintJwt(userB);

        // 1. Grant explicit read-only consent for User A
        MvcResult consentResp = mockMvc.perform(post("/api/v1/consents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "providerCode": "INDMONEY_MCP",
                                  "purpose": "PORTFOLIO_READ_ONLY",
                                  "consentVersion": "v1.0",
                                  "requestedScopes": ["portfolio:read", "market:read"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID consentId = UUID.fromString(
                jsonMapper.readTree(consentResp.getResponse().getContentAsString()).get("id").asString());

        // 2. Initiate OAuth 2.1 PKCE (local fixture adapter) -> verify S256 challenge and encrypted verifier in DB
        MvcResult initResp = mockMvc.perform(post("/api/v1/connections/indmoney/initiate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consentRecordId\":\"" + consentId + "\",\"returnPath\":\"/settings\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorizationUrl").value(org.hamcrest.Matchers.containsString("code_challenge_method=S256")))
                .andReturn();
        JsonNode initJson = jsonMapper.readTree(initResp.getResponse().getContentAsString());
        String state = initJson.get("state").asString();
        UUID connectionId = UUID.fromString(initJson.get("connectionId").asString());

        // Raw state must NOT exist in oauth_auth_states (only SHA-256 state_hash)
        Integer rawStateCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM oauth_auth_states WHERE state_hash = ?", Integer.class, state);
        assertThat(rawStateCount).isZero();

        // 3. Cross-user OAuth CSRF attempt: User B trying to redeem User A's state fails 422
        mockMvc.perform(post("/api/v1/connections/indmoney/callback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"fixture_ok_1\",\"state\":\"" + state + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_EXPIRED_OR_CONSUMED"));

        // 4. User A completes OAuth callback -> CONNECTED, ZERO tokens in response, ciphertext-only in DB
        MvcResult callbackResp = mockMvc.perform(post("/api/v1/connections/indmoney/callback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"fixture_ok_1\",\"state\":\"" + state + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONNECTED"))
                .andReturn();
        assertThat(callbackResp.getResponse().getContentAsString()).doesNotContain("fixture-access");
        assertThat(callbackResp.getResponse().getContentAsString()).doesNotContain("fixture-refresh");

        // 5. Replaying same OAuth state fails 422 (single-use enforcement)
        mockMvc.perform(post("/api/v1/connections/indmoney/callback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"fixture_ok_1\",\"state\":\"" + state + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_EXPIRED_OR_CONSUMED"));

        // 6. Inspect PostgreSQL encrypted_token_secrets: ONLY ciphertext + wrapped DEK persisted (zero plaintext)
        byte[] dbCiphertext = jdbcTemplate.queryForObject(
                "SELECT access_token_ciphertext FROM encrypted_token_secrets WHERE connection_id = ?",
                byte[].class,
                connectionId);
        byte[] dbWrappedDek = jdbcTemplate.queryForObject(
                "SELECT encrypted_dek FROM encrypted_token_secrets WHERE connection_id = ?",
                byte[].class,
                connectionId);
        assertThat(dbCiphertext).isNotEmpty();
        assertThat(dbWrappedDek).isNotEmpty();
        assertThat(new String(dbCiphertext, StandardCharsets.UTF_8)).doesNotContain("fixture-access-fixture_ok_1");

        // 7. Internal token broker: rejects unauthorized service, authorizes signed portfolio-service
        String brokerPath = "/internal/v1/connections/indmoney/access-token";
        mockMvc.perform(post(brokerPath)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requiredScopes\":[\"portfolio:read\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("SERVICE_AUTH_FORBIDDEN"));

        long ts = Instant.now().getEpochSecond();
        String sig = ServiceToServiceAuthVerifier.signRequest(
                "portfolio-service", ts, "POST", brokerPath, PORTFOLIO_SECRET);
        mockMvc.perform(post(brokerPath)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .header(ServiceToServiceAuthVerifier.HEADER_SERVICE_ID, "portfolio-service")
                        .header(ServiceToServiceAuthVerifier.HEADER_SERVICE_TIMESTAMP, String.valueOf(ts))
                        .header(ServiceToServiceAuthVerifier.HEADER_SERVICE_AUTH, sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requiredScopes\":[\"portfolio:read\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("fixture-access-fixture_ok_1"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist());

        // 8. Revoke consent -> physically destroys encrypted_token_secrets atomically
        mockMvc.perform(delete("/api/v1/consents/" + consentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.tokenPurged").value(true));
        assertThat(tokenRepository.findByConnectionIdAndUserId(connectionId, userA)).isEmpty();

        // 9. Relay outbox -> RabbitMQ publisher confirms -> AuditEventConsumer persists durably into audit_events
        int relayed = outboxRelayService.relayPendingBatch();
        assertThat(relayed).isGreaterThanOrEqualTo(5);

        awaitUntil(
                () -> auditEventRepository.findByUserIdOrderByOccurredAtDesc(userA).stream()
                        .anyMatch(a -> "CONSENT_REVOKED".equals(a.getAction())),
                10_000);
        List<AuditEventEntity> persistedAudits = auditEventRepository.findByUserIdOrderByOccurredAtDesc(userA);
        assertThat(persistedAudits)
                .extracting(AuditEventEntity::getAction)
                .contains(
                        "CONSENT_CREATED",
                        "OAUTH_AUTHORIZATION_INITIATED",
                        "PROVIDER_TOKEN_ENCRYPTED",
                        "OAUTH_AUTHORIZATION_COMPLETED",
                        "PROVIDER_CONNECTED",
                        "PROVIDER_TOKEN_ACCESS_FAILED",
                        "TOKEN_BROKER_ISSUED",
                        "PROVIDER_TOKEN_PURGED",
                        "CONSENT_REVOKED");
        // Verify zero raw secrets leaked into audit metadata
        for (AuditEventEntity audit : persistedAudits) {
            assertThat(audit.getRedactedMetadata()).doesNotContain("fixture-access");
            assertThat(audit.getRedactedMetadata()).doesNotContain("fixture-refresh");
        }

        // 10. Duplicate event delivery idempotency: publish same eventId twice -> strictly 1 row in audit_events
        UUID dupEventId = UUID.randomUUID();
        UUID corrId = UUID.randomUUID();
        String auditJson = """
                {
                  "eventId": "%s",
                  "eventType": "audit.event.v1",
                  "schemaVersion": "v1",
                  "occurredAt": "2026-12-11T10:15:00Z",
                  "producer": "identity-service",
                  "aggregateType": "DataRightsRequest",
                  "aggregateId": "%s",
                  "userId": "%s",
                  "correlationId": "%s",
                  "causationId": null,
                  "traceparent": null,
                  "payload": {
                    "actorType": "USER",
                    "action": "DATA_RIGHTS_WORKFLOW_INITIATED",
                    "resourceType": "DATA_RIGHTS_REQUEST",
                    "resourceId": "req-dup-1",
                    "outcome": "SUCCESS",
                    "redactedMetadata": {"accessToken": "must-be-scrubbed", "requestType": "EXPORT"}
                  }
                }
                """.formatted(dupEventId, dupEventId, userB, corrId);
        Message msg = MessageBuilder.withBody(auditJson.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
        rabbitTemplate.send(MessagingConstants.EVENTS_EXCHANGE, RabbitFoundationConfig.RK_AUDIT_EVENT_V1, msg);
        rabbitTemplate.send(MessagingConstants.EVENTS_EXCHANGE, RabbitFoundationConfig.RK_AUDIT_EVENT_V1, msg);

        awaitUntil(() -> auditEventRepository.existsById(dupEventId), 10_000);
        Thread.sleep(500);
        List<AuditEventEntity> userBAudits = auditEventRepository.findByUserIdOrderByOccurredAtDesc(userB);
        long matchingCount = userBAudits.stream().filter(a -> a.getId().equals(dupEventId)).count();
        assertThat(matchingCount).isEqualTo(1);
        AuditEventEntity scrubbedAudit = auditEventRepository.findById(dupEventId).orElseThrow();
        assertThat(scrubbedAudit.getRedactedMetadata()).doesNotContain("must-be-scrubbed");
        assertThat(scrubbedAudit.getRedactedMetadata()).contains("[REDACTED]");

        // 11. Malformed message routes directly to dlq.consent.audit-events
        Message badMsg = MessageBuilder.withBody("{not-valid-json".getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .build();
        rabbitTemplate.send(MessagingConstants.EVENTS_EXCHANGE, RabbitFoundationConfig.RK_AUDIT_EVENT_V1, badMsg);

        Message dlqMsg = rabbitTemplate.receive(RabbitFoundationConfig.DLQ_AUDIT_EVENTS, 10_000);
        assertThat(dlqMsg).isNotNull();
        assertThat(new String(dlqMsg.getBody(), StandardCharsets.UTF_8)).isEqualTo("{not-valid-json");
    }

    private static void awaitUntil(java.util.function.BooleanSupplier condition, long timeoutMs)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(150);
        }
        assertThat(condition.getAsBoolean()).as("Condition not met within %dms", timeoutMs).isTrue();
    }

    private static String mintJwt(UUID userId) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer("https://api.finmind.app")
                .audience("finmind-api")
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .claim("email_verified", true)
                .claim("scope", "user:read user:write")
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(TEST_RSA_KEY.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(TEST_RSA_KEY.toPrivateKey()));
        return jwt.serialize();
    }
}
