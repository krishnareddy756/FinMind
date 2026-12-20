package com.finmind.analytics.repository;

import com.finmind.analytics.domain.PeriodFinancialSummaryEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PeriodFinancialSummaryRepository extends JpaRepository<PeriodFinancialSummaryEntity, UUID> {

    Optional<PeriodFinancialSummaryEntity>
            findByUserIdAndPeriodStartAndPeriodEndAndReportingCurrencyAndFormulaVersion(
                    UUID userId,
                    LocalDate periodStart,
                    LocalDate periodEnd,
                    String reportingCurrency,
                    String formulaVersion);

    List<PeriodFinancialSummaryEntity> findByUserIdOrderByPeriodStartDesc(UUID userId);
}
