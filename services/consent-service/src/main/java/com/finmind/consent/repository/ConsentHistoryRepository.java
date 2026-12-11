package com.finmind.consent.repository;

import com.finmind.consent.domain.ConsentHistoryEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Strictly user-scoped, append-only consent history repository (A-SEC-14, BR-01).
 */
public interface ConsentHistoryRepository extends JpaRepository<ConsentHistoryEntity, UUID> {

    @Query("""
            SELECT h FROM ConsentHistoryEntity h
            WHERE h.userId = :userId
              AND (:consentIds IS NULL OR h.consentRecordId IN :consentIds)
            ORDER BY h.createdAt DESC, h.id DESC
            """)
    List<ConsentHistoryEntity> findUserHistoryFirstPage(
            @Param("userId") UUID userId, @Param("consentIds") List<UUID> consentIds, Pageable pageable);

    @Query("""
            SELECT h FROM ConsentHistoryEntity h
            WHERE h.userId = :userId
              AND (:consentIds IS NULL OR h.consentRecordId IN :consentIds)
              AND (h.createdAt < :cursorCreatedAt
                   OR (h.createdAt = :cursorCreatedAt AND h.id < :cursorId))
            ORDER BY h.createdAt DESC, h.id DESC
            """)
    List<ConsentHistoryEntity> findUserHistoryAfterCursor(
            @Param("userId") UUID userId,
            @Param("consentIds") List<UUID> consentIds,
            @Param("cursorCreatedAt") Instant cursorCreatedAt,
            @Param("cursorId") UUID cursorId,
            Pageable pageable);
}
