package com.finmind.consent.repository;

import com.finmind.consent.domain.ConnectionStatus;
import com.finmind.consent.domain.ExternalConnectionEntity;
import com.finmind.consent.domain.ProviderCode;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Strictly user-scoped external connection repository (BR-01, AC-02).
 */
public interface ExternalConnectionRepository extends JpaRepository<ExternalConnectionEntity, UUID> {

    List<ExternalConnectionEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);

    Optional<ExternalConnectionEntity> findTopByUserIdAndProviderCodeOrderByCreatedAtDesc(
            UUID userId, ProviderCode providerCode);

    Optional<ExternalConnectionEntity> findByUserIdAndProviderCodeAndStatusIn(
            UUID userId, ProviderCode providerCode, Collection<ConnectionStatus> statuses);

    List<ExternalConnectionEntity> findByUserIdAndConsentRecordIdAndStatusIn(
            UUID userId, UUID consentRecordId, Collection<ConnectionStatus> statuses);
}
