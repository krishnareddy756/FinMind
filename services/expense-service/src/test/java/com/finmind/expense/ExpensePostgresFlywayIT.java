package com.finmind.expense;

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
class ExpensePostgresFlywayIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("expense_db")
            .withUsername("expense_app")
            .withPassword("testpass");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void flywayV001ThroughV005ProvisionAllTablesAndSeedDefaults() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
                String.class);
        assertThat(tables)
                .contains(
                        "outbox_events",
                        "processed_events",
                        "categories",
                        "transactions",
                        "budgets",
                        "import_batches",
                        "import_staged_rows",
                        "import_validation_errors",
                        "duplicate_match_rules");

        Integer seededCategories = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM categories WHERE is_system = TRUE", Integer.class);
        Integer seededRule = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM duplicate_match_rules WHERE user_id IS NULL AND is_active = TRUE",
                Integer.class);
        assertThat(seededCategories).isGreaterThanOrEqualTo(13);
        assertThat(seededRule).isEqualTo(1);
    }

    @Test
    void budgetConstraintsEnforcePositiveLimitsValidPeriodAndPartialUniqueScopes() {
        UUID userId = UUID.randomUUID();
        UUID foodCat = UUID.fromString("00000000-0000-4000-8000-000000000102");

        assertThatThrownBy(() -> jdbcTemplate.update(
                        """
                        INSERT INTO budgets (
                            id, user_id, category_id, period_ym, limit_amount, currency,
                            rollover_enabled, version, created_at, updated_at
                        ) VALUES (?, ?, ?, '2026-11', 0.0000, 'INR', FALSE, 0, NOW(), NOW())
                        """,
                        UUID.randomUUID(),
                        userId,
                        foodCat))
                .isInstanceOf(DataIntegrityViolationException.class);

        jdbcTemplate.update(
                """
                INSERT INTO budgets (
                    id, user_id, category_id, period_ym, limit_amount, currency,
                    rollover_enabled, version, created_at, updated_at
                ) VALUES (?, ?, NULL, '2026-11', 50000.0000, 'INR', FALSE, 0, NOW(), NOW())
                """,
                UUID.randomUUID(),
                userId);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        """
                        INSERT INTO budgets (
                            id, user_id, category_id, period_ym, limit_amount, currency,
                            rollover_enabled, version, created_at, updated_at
                        ) VALUES (?, ?, NULL, '2026-11', 60000.0000, 'INR', FALSE, 0, NOW(), NOW())
                        """,
                        UUID.randomUUID(),
                        userId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void databaseConstraintsRejectNonPositiveAmountsInvalidTypesAndSelfReferences() {
        UUID txId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID foodCat = UUID.fromString("00000000-0000-4000-8000-000000000102");

        assertThatThrownBy(() -> jdbcTemplate.update(
                        """
                        INSERT INTO transactions (
                            id, user_id, tx_type, amount, currency, transaction_date, category_id,
                            source_type, version, created_at, updated_at
                        ) VALUES (?, ?, 'EXPENSE', 0.0000, 'INR', DATE '2026-11-10', ?, 'MANUAL', 0, NOW(), NOW())
                        """,
                        txId,
                        userId,
                        foodCat))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        """
                        INSERT INTO transactions (
                            id, user_id, tx_type, amount, currency, transaction_date, category_id,
                            source_type, version, created_at, updated_at
                        ) VALUES (?, ?, 'BUY_STOCK', 100.0000, 'INR', DATE '2026-11-10', ?, 'MANUAL', 0, NOW(), NOW())
                        """,
                        txId,
                        userId,
                        foodCat))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                        """
                        INSERT INTO transactions (
                            id, user_id, tx_type, amount, currency, transaction_date, category_id,
                            related_transaction_id, source_type, version, created_at, updated_at
                        ) VALUES (?, ?, 'REFUND', 50.0000, 'INR', DATE '2026-11-10', ?, ?, 'MANUAL', 0, NOW(), NOW())
                        """,
                        txId,
                        userId,
                        foodCat,
                        txId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
