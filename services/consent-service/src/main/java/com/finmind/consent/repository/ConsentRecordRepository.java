package com.finmind.consent.repository;

import com.finmind.consent.domain.ConsentPurpose;
import com.finmind.consent.domain.ConsentRecordEntity;
import com.finmind.consent.domain.ConsentStatus;
import com.finmind.consent.domain.ProviderCode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Strictly user-scoped repository enforcing tenant isolation (BR-01, AC-02).
 */
public interface ConsentRecordRepository extends JpaRepository<ConsentRecordEntity, UUID> {

    Optional<ConsentRecordEntity> findByIdAndUserId(UUID id, UUID userId);

    Optional<ConsentRecordEntity> findByUserIdAndIdempotencyKey(UUID userId, UUID idempotencyKey);

    Optional<ConsentRecordEntity> findByUserIdAndProviderCodeAndPurposeAndStatus(
            UUID userId, ProviderCode providerCode, ConsentPurpose purpose, ConsentStatus status);

    List<ConsentRecordEntity> findByUserIdOrderByGrantedAtDesc(UUID userId);

    List<ConsentRecordEntity> findByUserIdAndProviderCodeOrderByGrantedAtDesc(UUID userId, ProviderCode providerCode);

    List<ConsentRecordEntity> findByUserIdAndStatusOrderByGrantedAtDesc(UUID userId, ConsentStatus status);

    List<ConsentRecordEntity> findByUserIdAndProviderCodeAndStatusOrderByGrantedAtDesc(
            UUID userId, ProviderCode providerCode, ConsentStatus status);
}
