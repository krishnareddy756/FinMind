package com.finmind.consent.repository;

import com.finmind.consent.domain.EncryptedTokenSecretEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Strictly user-scoped KMS token vault repository confined to consent-service (ADR-008, A-MCS-01).
 */
public interface EncryptedTokenSecretRepository extends JpaRepository<EncryptedTokenSecretEntity, UUID> {

    Optional<EncryptedTokenSecretEntity> findByConnectionIdAndUserId(UUID connectionId, UUID userId);

    long deleteByConnectionIdAndUserId(UUID connectionId, UUID userId);

    long deleteByUserId(UUID userId);
}
