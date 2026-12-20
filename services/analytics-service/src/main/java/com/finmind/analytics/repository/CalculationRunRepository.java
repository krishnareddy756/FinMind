package com.finmind.analytics.repository;

import com.finmind.analytics.domain.CalculationRunEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CalculationRunRepository extends JpaRepository<CalculationRunEntity, UUID> {

    List<CalculationRunEntity> findByUserIdOrderByCreatedAtDesc(UUID userId);
}
