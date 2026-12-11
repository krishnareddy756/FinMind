package com.finmind.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Live PostgreSQL 16 + Flyway 12.11.0 (V001..V004) + Hibernate ddl-auto=validate integration test.
 * Verifies all 8 consent_audit_db tables, DB-level insights:write rejection, and append-only tamper resistance.
 */
@SpringBootTest(properties = {
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "finmind.outbox.relay-enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@Testcontainers(disabledWithoutDocker = true)
class ConsentPostgresFlywayIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("consent_audit_db")
            .withUsername("consent_app")
            .withPassword("testpass");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void flywayV001ThroughV004AllEightTablesMigrateCleanly() {
        Integer tableCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = 'public'
                  AND table_name IN (
                    'outbox_events',
                    'processed_events',
                    'consent_records',
                    'consent_history',
                    'external_connections',
                    'encrypted_token_secrets',
                    'oauth_auth_states',
                    'audit_events'
                  )
                """,
                Integer.class);
        assertThat(tableCount).isEqualTo(8);
    }

    @Test
    void databaseConstraintRejectsInsightsWriteScope() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                        """
                        INSERT INTO consent_records (
                            id, user_id, provider_code, purpose, consent_version,
                            granted_scopes, status, granted_at, created_at, updated_at
                        ) VALUES (?, ?, 'INDMONEY_MCP', 'PORTFOLIO_READ_ONLY', 'v1.0',
                                  '["portfolio:read","insights:write"]'::jsonb, 'ACTIVE', NOW(), NOW(), NOW())
                        """,
                        UUID.randomUUID(),
                        UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void appendOnlyImmutabilityBlocksUpdateAndDeleteOnAuditEventsAndConsentHistory() {
        UUID auditId = UUID.randomUUID();
        UUID corrId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO audit_events (
                    id, user_id, actor_type, source_service, action, resource_type,
                    resource_id, outcome, correlation_id, redacted_metadata, occurred_at, created_at
                ) VALUES (?, ?, 'SYSTEM', 'consent-service', 'CONSENT_CREATED', 'CONSENT_RECORD',
                          'res-1', 'SUCCESS', ?, '{}'::jsonb, NOW(), NOW())
                """,
                auditId,
                UUID.randomUUID(),
                corrId);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "UPDATE audit_events SET outcome = 'FAILURE' WHERE id = ?", auditId))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("append-only");

        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM audit_events WHERE id = ?", auditId))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("append-only");

        UUID consentId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID historyId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO consent_records (
                    id, user_id, provider_code, purpose, consent_version,
                    granted_scopes, status, granted_at, created_at, updated_at
                ) VALUES (?, ?, 'INDMONEY_MCP', 'PORTFOLIO_READ_ONLY', 'v1.0',
                          '["portfolio:read"]'::jsonb, 'ACTIVE', NOW(), NOW(), NOW())
                """,
                consentId,
                userId);
        jdbcTemplate.update(
                """
                INSERT INTO consent_history (
                    id, consent_record_id, user_id, event_action, consent_version,
                    scopes_snapshot, actor_type, correlation_id, created_at
                ) VALUES (?, ?, ?, 'GRANTED', 'v1.0', '["portfolio:read"]'::jsonb, 'USER', ?, NOW())
                """,
                historyId,
                consentId,
                userId,
                corrId);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "UPDATE consent_history SET event_action = 'EXPIRED' WHERE id = ?", historyId))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("append-only");

        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM consent_history WHERE id = ?", historyId))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("append-only");
    }
}
