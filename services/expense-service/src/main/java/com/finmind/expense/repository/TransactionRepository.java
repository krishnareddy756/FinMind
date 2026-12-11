package com.finmind.expense.repository;

import com.finmind.expense.domain.TransactionEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository
        extends JpaRepository<TransactionEntity, UUID>, JpaSpecificationExecutor<TransactionEntity> {

    Optional<TransactionEntity> findByIdAndUserIdAndDeletedAtIsNull(UUID id, UUID userId);

    Optional<TransactionEntity> findByUserIdAndIdempotencyKeyAndDeletedAtIsNull(UUID userId, UUID idempotencyKey);

    boolean existsByUserIdAndCategoryIdAndDeletedAtIsNull(UUID userId, UUID categoryId);

    @Query("""
            SELECT t FROM TransactionEntity t
            WHERE t.userId = :userId
              AND t.deletedAt IS NULL
              AND t.dedupFingerprint IN :fingerprints
            """)
    List<TransactionEntity> findActiveByUserIdAndDedupFingerprintIn(
            @Param("userId") UUID userId, @Param("fingerprints") Collection<String> fingerprints);

    @Modifying
    @Query("""
            UPDATE TransactionEntity t
            SET t.categoryId = :targetCategoryId, t.updatedAt = CURRENT_TIMESTAMP
            WHERE t.userId = :userId
              AND t.categoryId = :sourceCategoryId
              AND t.deletedAt IS NULL
            """)
    int reassignCategoryForUser(
            @Param("userId") UUID userId,
            @Param("sourceCategoryId") UUID sourceCategoryId,
            @Param("targetCategoryId") UUID targetCategoryId);
}
