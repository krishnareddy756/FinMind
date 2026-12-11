package com.finmind.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.finmind.identity.domain.AccountStatus;
import com.finmind.identity.domain.AuthIdentityEntity;
import com.finmind.identity.domain.RefreshSessionEntity;
import com.finmind.identity.domain.UserEntity;
import com.finmind.identity.domain.UserProfileEntity;
import com.finmind.identity.domain.VerificationTokenEntity;
import com.finmind.identity.domain.VerificationTokenType;
import com.finmind.identity.infrastructure.OpaqueTokenCodec;
import com.finmind.identity.repository.AuthIdentityRepository;
import com.finmind.identity.repository.RefreshSessionRepository;
import com.finmind.identity.repository.UserProfileRepository;
import com.finmind.identity.repository.UserRepository;
import com.finmind.identity.repository.VerificationTokenRepository;
import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

/**
 * Live PostgreSQL 16 + Flyway 12.11.0 (V001 + V002) + Hibernate 7 ddl-auto=validate integration test.
 * Verifies all 9 identity_db tables, unique/check constraints, and user-scoped repository queries.
 */
@SpringBootTest(properties = {
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@Testcontainers(disabledWithoutDocker = true)
class IdentityPostgresFlywayIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("identity_db")
            .withUsername("identity_app")
            .withPassword("testpass");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserProfileRepository userProfileRepository;

    @Autowired
    private AuthIdentityRepository authIdentityRepository;

    @Autowired
    private RefreshSessionRepository refreshSessionRepository;

    @Autowired
    private VerificationTokenRepository verificationTokenRepository;

    @Autowired
    private OpaqueTokenCodec opaqueTokenCodec;

    @Test
    void allNineIdentityDbTablesMigrateCleanly() {
        List<String> expectedTables = List.of(
                "outbox_events",
                "processed_events",
                "users",
                "user_profiles",
                "auth_identities",
                "refresh_sessions",
                "verification_tokens",
                "data_rights_requests",
                "data_rights_service_tasks");

        for (String table : expectedTables) {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = ?",
                    Integer.class,
                    table);
            assertThat(count).as("Expected table %s in identity_db", table).isEqualTo(1);
        }
    }

    @Test
    void repositoriesPersistUserProfileSessionTokensAndEnforceDbConstraints() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        UUID userId = UuidCreator.getTimeOrderedEpoch();
        UUID otherUserId = UuidCreator.getTimeOrderedEpoch();

        UserEntity user = new UserEntity(
                userId, "alice.m2@finmind.test", AccountStatus.PENDING_VERIFICATION, "v1.0", now, now);
        userRepository.saveAndFlush(user);

        UserProfileEntity profile =
                new UserProfileEntity(userId, "Alice Investor", "en-IN", "Asia/Kolkata", "INR", now);
        userProfileRepository.saveAndFlush(profile);

        AuthIdentityEntity identity = AuthIdentityEntity.localPassword(
                UuidCreator.getTimeOrderedEpoch(), userId, "alice.m2@finmind.test", "$encoded-hash-placeholder$", now);
        authIdentityRepository.saveAndFlush(identity);

        String rawVerifyToken = opaqueTokenCodec.generateOpaqueToken();
        String verifyHash = opaqueTokenCodec.sha256Hex(rawVerifyToken);
        VerificationTokenEntity verifyEntity = new VerificationTokenEntity(
                UuidCreator.getTimeOrderedEpoch(),
                userId,
                VerificationTokenType.EMAIL_VERIFICATION,
                verifyHash,
                now.plus(1, ChronoUnit.HOURS),
                now);
        verificationTokenRepository.saveAndFlush(verifyEntity);

        UUID sessionId = UuidCreator.getTimeOrderedEpoch();
        String refreshHash = opaqueTokenCodec.sha256Hex(opaqueTokenCodec.generateOpaqueToken());
        RefreshSessionEntity session = new RefreshSessionEntity(
                sessionId,
                userId,
                UuidCreator.getTimeOrderedEpoch(),
                refreshHash,
                UuidCreator.getTimeOrderedEpoch(),
                "Chrome/Win",
                "127.0.0.0/24",
                now.plus(7, ChronoUnit.DAYS),
                now);
        refreshSessionRepository.saveAndFlush(session);

        // User-scoped lookup succeeds for owner and returns empty for another user (A-SEC-03)
        assertThat(refreshSessionRepository.findByIdAndUserId(sessionId, userId)).isPresent();
        assertThat(refreshSessionRepository.findByIdAndUserId(sessionId, otherUserId)).isEmpty();
        assertThat(userRepository.findActiveByEmailIgnoreCase("ALICE.M2@FINMIND.TEST")).isPresent();
        assertThat(verificationTokenRepository.findByTokenHashAndTokenType(
                        verifyHash, VerificationTokenType.EMAIL_VERIFICATION))
                .isPresent();

        // Duplicate email (case-insensitive) must be rejected by PostgreSQL uq_users_email_active
        UserEntity duplicateEmail = new UserEntity(
                otherUserId, "ALICE.M2@finmind.test", AccountStatus.PENDING_VERIFICATION, "v1.0", now, now);
        assertThatThrownBy(() -> userRepository.saveAndFlush(duplicateEmail))
                .isInstanceOf(DataIntegrityViolationException.class);

        // DB CHECK constraint must reject LOCAL_PASSWORD with NULL password_hash
        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO auth_identities (id, user_id, provider, provider_subject, password_hash, verified_ownership, created_at, updated_at) "
                                + "VALUES (?, ?, 'LOCAL_PASSWORD', 'null-pass@test', NULL, FALSE, NOW(), NOW())",
                        UuidCreator.getTimeOrderedEpoch(),
                        userId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
