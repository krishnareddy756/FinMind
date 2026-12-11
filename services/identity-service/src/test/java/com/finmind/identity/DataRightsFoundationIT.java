package com.finmind.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finmind.identity.domain.IdentityOutboxEventEntity;
import com.finmind.identity.infrastructure.AuthEmailSender;
import com.finmind.identity.repository.IdentityOutboxEventRepository;
import com.finmind.identity.repository.UserRepository;
import com.redis.testcontainers.RedisContainer;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * M3 Gate 4 Data-Rights foundation integration test against Testcontainers PostgreSQL 16 + Redis 7.
 * Verifies export & deletion request registration, idempotency, user isolation, password check,
 * RabbitMQ outbox event creation, and strictly GATED non-destructive execution (OQ-20..22 remain pending).
 */
@SpringBootTest(properties = {
        "HEALTH_RABBIT_ENABLED=false",
        "finmind.outbox.relay-enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class DataRightsFoundationIT {

    private static final String PASSWORD = "FinMind#DataRights2026!";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("identity_db")
            .withUsername("identity_app")
            .withPassword("testpass");

    @Container
    @ServiceConnection
    static RedisContainer redis = new RedisContainer("redis:7-alpine");

    @TestConfiguration
    static class CapturingEmailConfig {
        @Bean
        @Primary
        CapturingSender capturingSender() {
            return new CapturingSender();
        }
    }

    static class CapturingSender implements AuthEmailSender {
        final Map<String, String> verifyTokens = new ConcurrentHashMap<>();

        @Override
        public void sendVerificationEmail(String to, String displayName, String rawToken, Instant expiresAt) {
            verifyTokens.put(to.toLowerCase(), rawToken);
        }

        @Override
        public void sendPasswordResetEmail(String to, String displayName, String rawToken, Instant expiresAt) {}
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CapturingSender emailSender;

    @Autowired
    private IdentityOutboxEventRepository outboxRepository;

    @Autowired
    private UserRepository userRepository;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void registersTracksAndIsolatesGatedExportAndDeletionRequestsWithoutIrreversibleDeletion() throws Exception {
        String emailA = "dr.a." + UUID.randomUUID().toString().substring(0, 8) + "@finmind.test";
        String emailB = "dr.b." + UUID.randomUUID().toString().substring(0, 8) + "@finmind.test";
        String jwtA = registerVerifyAndLogin(emailA, "198.51.100.41");
        String jwtB = registerVerifyAndLogin(emailB, "198.51.100.42");

        // 1. Create export request (202 Accepted, executionGated=true, 6 downstream service tasks)
        UUID exportIdemKey = UUID.randomUUID();
        MvcResult exportRes = mockMvc.perform(post("/api/v1/me/export-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .header("Idempotency-Key", exportIdemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exportFormat\":\"JSON_BUNDLE\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requestType").value("EXPORT"))
                .andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(jsonPath("$.executionGated").value(true))
                .andExpect(jsonPath("$.serviceTasks.length()").value(6))
                .andReturn();
        UUID exportRequestId = UUID.fromString(
                jsonMapper.readTree(exportRes.getResponse().getContentAsString()).get("requestId").asString());

        // 2. Idempotent replay returns same requestId
        mockMvc.perform(post("/api/v1/me/export-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .header("Idempotency-Key", exportIdemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exportFormat\":\"JSON_BUNDLE\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requestId").value(exportRequestId.toString()));

        // 3. Cross-user isolation: User B receives 404 on User A's export request
        mockMvc.perform(get("/api/v1/me/export-requests/" + exportRequestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtB))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        // 4. Deletion request requires exact phrase + valid password; wrong password -> 401
        mockMvc.perform(post("/api/v1/me/deletion-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmationText\":\"DELETE MY ACCOUNT\",\"currentPassword\":\"Wrong#Pass99!\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CREDENTIALS"));

        // 5. Valid deletion request registers cleanly (202, executionGated=true) WITHOUT deleting the user account
        MvcResult delRes = mockMvc.perform(post("/api/v1/me/deletion-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtA)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmationText\":\"DELETE MY ACCOUNT\",\"currentPassword\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requestType").value("DELETION"))
                .andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(jsonPath("$.executionGated").value(true))
                .andExpect(jsonPath("$.serviceTasks.length()").value(6))
                .andReturn();
        UUID deletionRequestId = UUID.fromString(
                jsonMapper.readTree(delRes.getResponse().getContentAsString()).get("requestId").asString());

        // Account remains intact (not irreversibly deleted while OQ-21/OQ-22 are pending)
        assertThat(userRepository.existsActiveByEmailIgnoreCase(emailA)).isTrue();

        // Cross-user isolation on deletion request
        mockMvc.perform(get("/api/v1/me/deletion-requests/" + deletionRequestId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtB))
                .andExpect(status().isNotFound());

        // Verify RabbitMQ outbox events (workflow initiation + audit.event.v1) were durably enqueued
        List<IdentityOutboxEventEntity> exportEvents =
                outboxRepository.findByAggregateIdOrderByCreatedAtAsc(exportRequestId);
        assertThat(exportEvents)
                .extracting(IdentityOutboxEventEntity::getEventType)
                .containsExactlyInAnyOrder("identity.user.export-requested.v1", "audit.event.v1");

        List<IdentityOutboxEventEntity> deletionEvents =
                outboxRepository.findByAggregateIdOrderByCreatedAtAsc(deletionRequestId);
        assertThat(deletionEvents)
                .extracting(IdentityOutboxEventEntity::getEventType)
                .containsExactlyInAnyOrder("identity.user.deletion-requested.v1", "audit.event.v1");
    }

    private String registerVerifyAndLogin(String email, String ip) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s",
                                  "displayName": "Data Rights User",
                                  "tosVersion": "v1.0"
                                }
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());

        String verifyToken = emailSender.verifyTokens.get(email.toLowerCase());
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + verifyToken + "\"}"))
                .andExpect(status().isOk());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = jsonMapper.readTree(loginRes.getResponse().getContentAsString());
        return json.get("accessToken").asString();
    }
}
