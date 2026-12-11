package com.finmind.expense.repository;

import com.finmind.expense.domain.DuplicateMatchRuleEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DuplicateMatchRuleRepository extends JpaRepository<DuplicateMatchRuleEntity, UUID> {

    Optional<DuplicateMatchRuleEntity> findFirstByUserIdAndActiveTrue(UUID userId);

    Optional<DuplicateMatchRuleEntity> findFirstByUserIdIsNullAndActiveTrue();
}
