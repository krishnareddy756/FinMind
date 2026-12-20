package com.finmind.analytics.repository;

import com.finmind.analytics.domain.DashboardProjectionEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DashboardProjectionRepository extends JpaRepository<DashboardProjectionEntity, UUID> {

    Optional<DashboardProjectionEntity> findByUserIdAndPeriodKeyAndReportingCurrency(
            UUID userId, String periodKey, String reportingCurrency);

    List<DashboardProjectionEntity> findByUserId(UUID userId);
}
