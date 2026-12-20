package com.finmind.analytics.repository;

import com.finmind.analytics.domain.FxRateSnapshotEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FxRateSnapshotRepository extends JpaRepository<FxRateSnapshotEntity, UUID> {

    Optional<FxRateSnapshotEntity> findFirstByBaseCurrencyAndQuoteCurrencyOrderByEffectiveAtDesc(
            String baseCurrency, String quoteCurrency);
}
