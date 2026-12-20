package com.finmind.expense.repository;

import com.finmind.expense.domain.TransactionEntity;
import com.finmind.expense.domain.TransactionType;
import java.math.BigDecimal;
import java.time.LocalDate;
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

    interface CurrencyTypeAggregate {
        String getCurrency();

        TransactionType getTxType();

        BigDecimal getTotalAmount();

        long getTxCount();
    }

    interface CurrencyCategoryAggregate {
        String getCurrency();

        UUID getCategoryId();

        BigDecimal getTotalAmount();

        long getTxCount();
    }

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

    @Query("""
            SELECT t.currency AS currency,
                   t.txType AS txType,
                   SUM(t.amount) AS totalAmount,
                   COUNT(t) AS txCount
            FROM TransactionEntity t
            WHERE t.userId = :userId
              AND t.deletedAt IS NULL
              AND t.transactionDate >= :fromDate
              AND t.transactionDate <= :toDate
            GROUP BY t.currency, t.txType
            """)
    List<CurrencyTypeAggregate> aggregatePeriodByCurrencyAndType(
            @Param("userId") UUID userId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate);

    @Query("""
            SELECT t.currency AS currency,
                   t.categoryId AS categoryId,
                   SUM(t.amount) AS totalAmount,
                   COUNT(t) AS txCount
            FROM TransactionEntity t
            WHERE t.userId = :userId
              AND t.deletedAt IS NULL
              AND t.txType = :txType
              AND t.transactionDate >= :fromDate
              AND t.transactionDate <= :toDate
              AND (:currency IS NULL OR t.currency = :currency)
            GROUP BY t.currency, t.categoryId
            """)
    List<CurrencyCategoryAggregate> aggregateCategoryBreakdown(
            @Param("userId") UUID userId,
            @Param("txType") TransactionType txType,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            @Param("currency") String currency);
}
