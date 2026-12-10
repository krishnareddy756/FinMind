package com.finmind.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Live PostgreSQL 16 + Flyway 12.11.0 + Hibernate ddl-auto=validate integration test.
 * Automatically executes when Docker daemon is available; skipped cleanly without faking results when Docker is stopped.
 */
@SpringBootTest(properties = {
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@Testcontainers(disabledWithoutDocker = true)
class PortfolioPostgresFlywayIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("portfolio_db")
            .withUsername("portfolio_app")
            .withPassword("testpass");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void flywayV001FoundationMessagingTablesMigrateCleanly() {
        Integer outboxExists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'outbox_events'",
                Integer.class);
        Integer processedExists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'processed_events'",
                Integer.class);
        assertThat(outboxExists).isEqualTo(1);
        assertThat(processedExists).isEqualTo(1);
    }
}
