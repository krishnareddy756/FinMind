package com.finmind.analytics.repository;

import com.finmind.analytics.domain.NetWorthSnapshotEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NetWorthSnapshotRepository extends JpaRepository<NetWorthSnapshotEntity, UUID> {

    Optional<NetWorthSnapshotEntity> findFirstByUserIdAndReportingCurrencyOrderBySnapshotDateDescComputedAtDesc(
            UUID userId, String reportingCurrency);
}
