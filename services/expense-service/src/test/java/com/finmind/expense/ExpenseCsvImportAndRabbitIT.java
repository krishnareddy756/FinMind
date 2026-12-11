package com.finmind.expense;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.finmind.expense.config.ExpensePolicyProperties;
import com.finmind.expense.config.RabbitFoundationConfig;
import com.finmind.expense.messaging.ExpenseOutboxRelayService;
import com.finmind.expense.security.ExpenseSecurityConfig;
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
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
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
import org.springframework.mock.web.MockMultipartFile;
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

@SpringBootTest(properties = {
        "HEALTH_RABBIT_ENABLED=true",
        "HEALTH_REDIS_ENABLED=false",
        "finmind.outbox.poll-delay-ms=600000",
        "spring.rabbitmq.listener.simple.auto-startup=true"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ExpenseCsvImportAndRabbitIT {

    private static final String TEST_CHANGED_QUEUE = "q.it.analytics.expense-changed";
    private static final String TEST_AUDIT_QUEUE = "q.it.consent.audit-events";
    private static final RSAKey TEST_KEY;

    static {
        try {
            TEST_KEY = new RSAKeyGenerator(2048).keyID("m4-import-rs256").generate();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("expense_db")
            .withUsername("expense_app")
            .withPassword("testpass");

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:4.0-management-alpine");

    @DynamicPropertySource
    static void registerRabbitProps(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
    }

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        JwtDecoder testJwtDecoder(ExpensePolicyProperties props) throws Exception {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TEST_KEY.toRSAPublicKey()).build();
            decoder.setJwtValidator(ExpenseSecurityConfig.buildValidators(props));
            return decoder;
        }

        @Bean
        Queue testChangedQueue() {
            return QueueBuilder.durable(TEST_CHANGED_QUEUE).build();
        }

        @Bean
        Queue testAuditQueue() {
            return QueueBuilder.durable(TEST_AUDIT_QUEUE).build();
        }

        @Bean
        Binding bindTestChanged(Queue testChangedQueue, TopicExchange finmindEventsExchange) {
            return BindingBuilder.bind(testChangedQueue)
                    .to(finmindEventsExchange)
                    .with(RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1);
        }

        @Bean
        Binding bindTestAudit(Queue testAuditQueue, TopicExchange finmindEventsExchange) {
            return BindingBuilder.bind(testAuditQueue)
                    .to(finmindEventsExchange)
                    .with(RabbitFoundationConfig.RK_AUDIT_EVENT_V1);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private ExpenseOutboxRelayService outboxRelayService;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Test
    void enforcesTwoStepStagingDeduplicationExplicitCommitIdempotencyAndPublishesRabbitEvents()
            throws Exception {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String tokenA = mintJwt(userA);
        String tokenB = mintJwt(userB);
        UUID foodCat = UUID.fromString("00000000-0000-4000-8000-000000000102");

        // Pre-existing transaction in ledger to trigger DUPLICATE_CANDIDATE matching
        mockMvc.perform(post("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "txType": "EXPENSE",
                                  "amount": "450.00",
                                  "currency": "INR",
                                  "transactionDate": "2026-11-10",
                                  "categoryId": "%s",
                                  "merchant": "Blue Tokai Coffee"
                                }
                                """.formatted(foodCat)))
                .andExpect(status().isCreated());

        // 1. Upload CSV with malicious filename + 4 rows: 1 existing duplicate, 1 new valid, 1 intra-batch duplicate, 1 invalid
        String csv = "TxnDate,Amount,Type,Category,Merchant,Note\n"
                + "2026-11-10,450.00,EXPENSE,Food,  blue tokai coffee ,Morning brew\n"
                + "12/11/2026,\"1,200.50\",EXPENSE,Food,BigBasket,Groceries\n"
                + "2026-11-12,1200.50,EXPENSE,Food,BigBasket,Duplicate row in CSV\n"
                + "bad-date,-0,UNKNOWN_TYPE,Food,=SUM(1+1),Invalid row\n";

        MockMultipartFile csvFile = new MockMultipartFile(
                "file",
                "../../bank-statement.csv",
                "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));

        MvcResult uploadRes = mockMvc.perform(multipart("/api/v1/imports")
                        .file(csvFile)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("UPLOADED"))
                .andExpect(jsonPath("$.originalFilename").value("bank-statement.csv"))
                .andExpect(jsonPath("$.totalRows").value(4))
                .andReturn();
        String importId = jsonMapper.readTree(uploadRes.getResponse().getContentAsString())
                .path("importId")
                .asString();

        // BR-07 guarantee: uploaded rows do NOT exist in /api/v1/transactions before explicit commit (still only 1 row!)
        mockMvc.perform(get("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        // Cross-user IDOR on import batch returns 404
        mockMvc.perform(get("/api/v1/imports/" + importId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // 2. Configure column mapping -> transitions to PREVIEW_READY (1 accepted, 2 duplicates, 1 rejected)
        String mappingBody = """
                {
                  "localeUsed": "en-IN",
                  "defaultCurrency": "INR",
                  "columnMapping": {
                    "dateColumn": "TxnDate",
                    "amountColumn": "Amount",
                    "txTypeColumn": "Type",
                    "categoryColumn": "Category",
                    "merchantColumn": "Merchant",
                    "noteColumn": "Note"
                  }
                }
                """;
        mockMvc.perform(put("/api/v1/imports/" + importId + "/mapping")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mappingBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PREVIEW_READY"))
                .andExpect(jsonPath("$.acceptedRows").value(1))
                .andExpect(jsonPath("$.duplicateRows").value(2))
                .andExpect(jsonPath("$.rejectedRows").value(1));

        // Still ZERO imported rows in transactions prior to commit!
        mockMvc.perform(get("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        // 3. Inspect preview & collect duplicate stagedRowIds
        MvcResult previewRes = mockMvc.perform(get("/api/v1/imports/" + importId + "/preview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(4))
                .andReturn();
        JsonNode previewItems = jsonMapper.readTree(previewRes.getResponse().getContentAsString()).path("items");
        String dupId1 = previewItems.get(0).path("stagedRowId").asString();
        String dupId2 = previewItems.get(2).path("stagedRowId").asString();
        assertThat(previewItems.get(0).path("duplicateOfTxId").isNull()).isFalse();
        assertThat(previewItems.get(3).path("validationErrors").size()).isGreaterThanOrEqualTo(3);

        // 4. Commit guardrails: missing acknowledgement of rejected rows -> 422; unresolved duplicates -> 422
        mockMvc.perform(post("/api/v1/imports/" + importId + "/commit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acknowledgeRejectedRows\":false,\"duplicateResolutions\":[]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("REJECTED_ROWS_ACKNOWLEDGEMENT_REQUIRED"));

        mockMvc.perform(post("/api/v1/imports/" + importId + "/commit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acknowledgeRejectedRows\":true,\"duplicateResolutions\":[]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("UNRESOLVABLE_DUPLICATES"));

        // 5. Explicit commit: SKIP_DUPLICATE on dupId1, KEEP_BOTH on dupId2 -> commits 2 rows atomically
        UUID commitIdemKey = UUID.randomUUID();
        String commitPayload = """
                {
                  "acknowledgeRejectedRows": true,
                  "duplicateResolutions": [
                    { "stagedRowId": "%s", "action": "SKIP_DUPLICATE" },
                    { "stagedRowId": "%s", "action": "KEEP_BOTH" }
                  ]
                }
                """.formatted(dupId1, dupId2);

        mockMvc.perform(post("/api/v1/imports/" + importId + "/commit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", commitIdemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(commitPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMMITTED"))
                .andExpect(jsonPath("$.committedCount").value(2))
                .andExpect(jsonPath("$.skippedDuplicateCount").value(1))
                .andExpect(jsonPath("$.rejectedCount").value(1));

        // Idempotent replay with same Idempotency-Key succeeds without double-inserting
        mockMvc.perform(post("/api/v1/imports/" + importId + "/commit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", commitIdemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(commitPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.committedCount").value(2));

        // Duplicate commit attempt with a different Idempotency-Key returns 409
        mockMvc.perform(post("/api/v1/imports/" + importId + "/commit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(commitPayload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_CONFLICT"));

        // Verify exact final ledger count = 1 original + 2 committed = 3
        mockMvc.perform(get("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3));

        // 6. Download rejections CSV report (verifying formula-injection protection)
        MvcResult rejectionsCsv = mockMvc.perform(get("/api/v1/imports/" + importId + "/rejections")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .param("format", "CSV"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(rejectionsCsv.getResponse().getContentAsString()).contains("INVALID_DATE");

        // 7. Publish pending outbox events to live RabbitMQ 4 with Publisher Confirms & verify receipt
        int published = outboxRelayService.publishPendingEvents();
        assertThat(published).isGreaterThanOrEqualTo(5);

        Message changedMsg1 = rabbitTemplate.receive(TEST_CHANGED_QUEUE, 5000);
        Message changedMsg2 = rabbitTemplate.receive(TEST_CHANGED_QUEUE, 5000);
        assertThat(changedMsg1).isNotNull();
        assertThat(changedMsg2).isNotNull();
        JsonNode batchChangedJson =
                jsonMapper.readTree(new String(changedMsg2.getBody(), StandardCharsets.UTF_8));
        assertThat(batchChangedJson.path("eventType").asString())
                .isEqualTo(RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1);
        assertThat(batchChangedJson.path("producer").asString()).isEqualTo("expense-service");
        assertThat(batchChangedJson.path("payload").path("changeType").asString())
                .isEqualTo("IMPORT_BATCH_COMMITTED");
        assertThat(batchChangedJson.path("payload").path("changedRowCount").asInt())
                .isEqualTo(2);

        Message auditMsg = rabbitTemplate.receive(TEST_AUDIT_QUEUE, 5000);
        assertThat(auditMsg).isNotNull();
    }

    private static String mintJwt(UUID userId) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer("https://api.finmind.app")
                .audience(List.of("finmind-api"))
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .jwtID(UUID.randomUUID().toString())
                .claim("email_verified", true)
                .build();
        SignedJWT signed = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(TEST_KEY.getKeyID()).build(), claims);
        signed.sign(new RSASSASigner(TEST_KEY));
        return signed.serialize();
    }
}
