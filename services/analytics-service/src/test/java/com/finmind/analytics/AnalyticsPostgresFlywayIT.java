package com.finmind.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = {
        "finmind.outbox.relay-enabled=false",
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@Testcontainers(disabledWithoutDocker = true)
class AnalyticsPostgresFlywayIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("analytics_db")
            .withUsername("analytics_app")
            .withPassword("testpass");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void flywayV001ThroughV003ProvisionAllEightTablesAndEnforceBr15FxProvenanceAtDbLevel() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
                String.class);
        assertThat(tables)
                .contains(
                        "outbox_events",
                        "processed_events",
                        "fx_rate_snapshots",
                        "dashboard_projections",
                        "period_financial_summaries",
                        "net_worth_snapshots",
                        "net_worth_components",
                        "calculation_runs");

        UUID userId = UUID.randomUUID();
        UUID snapId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO net_worth_snapshots (
                    id, user_id, snapshot_date, reporting_currency, completeness_status,
                    missing_categories, total_assets, total_liabilities, net_worth_amount,
                    computed_at, created_at
                ) VALUES (?, ?, DATE '2026-11-30', 'INR', 'PARTIAL', '["LIABILITIES"]'::jsonb, NULL, NULL, NULL, NOW(), NOW())
                """,
                snapId,
                userId);

        // Unsourced USD -> INR conversion with non-null converted_amount MUST be rejected by ck_nw_components_fx_provenance (BR-15)
        assertThatThrownBy(() -> jdbcTemplate.update(
                        """
                        INSERT INTO net_worth_components (
                            id, snapshot_id, user_id, component_kind, asset_class, source_service,
                            original_currency, original_amount, reporting_currency, converted_amount,
                            fx_rate_snapshot_id, is_stale, retrieved_at
                        ) VALUES (?, ?, ?, 'ASSET', 'US_EQUITY', 'portfolio-service', 'USD', 100.0000, 'INR', 8450.0000, NULL, FALSE, NOW())
                        """,
                        UUID.randomUUID(),
                        snapId,
                        userId))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Unconverted USD component with converted_amount = NULL is permitted (OQ-12 per-currency fallback)
        int insertedUnconverted = jdbcTemplate.update(
                """
                INSERT INTO net_worth_components (
                    id, snapshot_id, user_id, component_kind, asset_class, source_service,
                    original_currency, original_amount, reporting_currency, converted_amount,
                    fx_rate_snapshot_id, is_stale, retrieved_at
                ) VALUES (?, ?, ?, 'ASSET', 'US_EQUITY', 'portfolio-service', 'USD', 100.0000, 'INR', NULL, NULL, FALSE, NOW())
                """,
                UUID.randomUUID(),
                snapId,
                userId);
        assertThat(insertedUnconverted).isEqualTo(1);
    }
}
