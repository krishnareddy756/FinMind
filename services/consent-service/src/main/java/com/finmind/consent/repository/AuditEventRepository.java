package com.finmind.consent.repository;

import com.finmind.consent.domain.AuditEventEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Append-only audit event repository (ADR-008 / DMD-006 / OQ-54).
 * Raw audit events remain strictly internal and are never exposed via public browser endpoints.
 */
public interface AuditEventRepository extends JpaRepository<AuditEventEntity, UUID> {

    List<AuditEventEntity> findByUserIdOrderByOccurredAtDesc(UUID userId);

    List<AuditEventEntity> findByCorrelationIdOrderByOccurredAtAsc(UUID correlationId);
}
