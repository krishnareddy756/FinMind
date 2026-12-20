package com.finmind.expense.repository;

import com.finmind.expense.domain.BudgetEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BudgetRepository extends JpaRepository<BudgetEntity, UUID> {

    Optional<BudgetEntity> findByIdAndUserIdAndDeletedAtIsNull(UUID id, UUID userId);

    Optional<BudgetEntity> findByUserIdAndIdempotencyKeyAndDeletedAtIsNull(UUID userId, UUID idempotencyKey);

    boolean existsByUserIdAndCategoryIdAndDeletedAtIsNull(UUID userId, UUID categoryId);

    @Query("""
            SELECT COUNT(b) > 0 FROM BudgetEntity b
            WHERE b.userId = :userId
              AND b.periodYm = :periodYm
              AND b.categoryId IS NULL
              AND b.deletedAt IS NULL
            """)
    boolean existsActiveOverallBudget(@Param("userId") UUID userId, @Param("periodYm") String periodYm);

    @Query("""
            SELECT COUNT(b) > 0 FROM BudgetEntity b
            WHERE b.userId = :userId
              AND b.categoryId = :categoryId
              AND b.periodYm = :periodYm
              AND b.deletedAt IS NULL
            """)
    boolean existsActiveCategoryBudget(
            @Param("userId") UUID userId, @Param("categoryId") UUID categoryId, @Param("periodYm") String periodYm);

    @Query("""
            SELECT b FROM BudgetEntity b
            WHERE b.userId = :userId
              AND b.deletedAt IS NULL
              AND (:periodYm IS NULL OR b.periodYm = :periodYm)
            ORDER BY b.periodYm DESC, b.createdAt ASC
            """)
    List<BudgetEntity> findActiveForUser(@Param("userId") UUID userId, @Param("periodYm") String periodYm);
}
