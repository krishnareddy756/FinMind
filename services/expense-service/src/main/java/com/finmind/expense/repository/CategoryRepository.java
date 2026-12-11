package com.finmind.expense.repository;

import com.finmind.expense.domain.CategoryEntity;
import com.finmind.expense.domain.CategoryType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CategoryRepository extends JpaRepository<CategoryEntity, UUID> {

    @Query("""
            SELECT c FROM CategoryEntity c
            WHERE c.deletedAt IS NULL
              AND (c.system = true OR c.userId = :userId)
              AND (:categoryType IS NULL OR c.categoryType = :categoryType)
              AND (:includeInactive = true OR c.active = true)
            ORDER BY c.system DESC, c.categoryType ASC, LOWER(c.name) ASC
            """)
    List<CategoryEntity> findVisibleForUser(
            @Param("userId") UUID userId,
            @Param("categoryType") CategoryType categoryType,
            @Param("includeInactive") boolean includeInactive);

    @Query("""
            SELECT c FROM CategoryEntity c
            WHERE c.id = :id
              AND c.deletedAt IS NULL
              AND (c.system = true OR c.userId = :userId)
            """)
    Optional<CategoryEntity> findVisibleByIdForUser(@Param("id") UUID id, @Param("userId") UUID userId);

    @Query("""
            SELECT COUNT(c) > 0 FROM CategoryEntity c
            WHERE c.userId = :userId
              AND c.system = false
              AND c.deletedAt IS NULL
              AND c.categoryType = :categoryType
              AND LOWER(c.name) = LOWER(:name)
              AND (:excludeId IS NULL OR c.id <> :excludeId)
            """)
    boolean existsDuplicateUserCategory(
            @Param("userId") UUID userId,
            @Param("name") String name,
            @Param("categoryType") CategoryType categoryType,
            @Param("excludeId") UUID excludeId);
}
