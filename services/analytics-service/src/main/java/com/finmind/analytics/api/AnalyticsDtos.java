package com.finmind.analytics.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.finmind.common.finance.FinancialWireModels.CalculationDisclosure;
import com.finmind.common.finance.FinancialWireModels.DataAvailabilityStatus;
import com.finmind.common.finance.FinancialWireModels.FreshnessMetadata;
import com.finmind.common.finance.FinancialWireModels.FxConversionMetadata;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class AnalyticsDtos {

    private AnalyticsDtos() {}

    public record MoneyWire(String amount, String currency) {}

    public record CurrencyCashFlowTotals(
            String currency,
            String totalIncome,
            String totalExpenses,
            String totalRefunds,
            String totalTransfers,
            String totalInvestmentContributions,
            String netCashFlow,
            int transactionCount) {}

    public record CashFlowWidgetResponse(
            @JsonInclude(Include.NON_NULL) UUID calculationRunId,
            DataAvailabilityStatus dataStatus,
            LocalDate periodStart,
            LocalDate periodEnd,
            boolean isPeriodComplete,
            String coverageDisclosure,
            String reportingCurrency,
            FxConversionMetadata fxConversion,
            List<CurrencyCashFlowTotals> totalsByCurrency,
            FreshnessMetadata freshness) {

        public CashFlowWidgetResponse withCalculationRunId(UUID runId) {
            return new CashFlowWidgetResponse(
                    runId,
                    dataStatus,
                    periodStart,
                    periodEnd,
                    isPeriodComplete,
                    coverageDisclosure,
                    reportingCurrency,
                    fxConversion,
                    totalsByCurrency,
                    freshness);
        }
    }

    public record SavingsByCurrencyDto(
            String currency,
            String incomeAmount,
            String expenseAmount,
            String savingsAmount,
            String savingsRatePct) {}

    public record SavingsWidgetResponse(
            @JsonInclude(Include.NON_NULL) UUID calculationRunId,
            DataAvailabilityStatus dataStatus,
            LocalDate periodStart,
            LocalDate periodEnd,
            String reportingCurrency,
            List<SavingsByCurrencyDto> savingsByCurrency,
            CalculationDisclosure calculationDisclosure,
            FxConversionMetadata fxConversion,
            FreshnessMetadata freshness) {

        public SavingsWidgetResponse withCalculationRunId(UUID runId) {
            return new SavingsWidgetResponse(
                    runId,
                    dataStatus,
                    periodStart,
                    periodEnd,
                    reportingCurrency,
                    savingsByCurrency,
                    calculationDisclosure,
                    fxConversion,
                    freshness);
        }
    }

    public record PortfolioHeadlineWidget(
            DataAvailabilityStatus dataStatus,
            String totalCurrentValue,
            String totalInvestedValue,
            String totalUnrealizedPnl,
            String returnPct,
            String returnMethod,
            List<MoneyWire> currencySubtotals,
            FreshnessMetadata freshness) {}

    public record NetWorthComponentDto(
            String componentKind,
            String assetClass,
            String sourceService,
            String sourceProvider,
            MoneyWire originalMoney,
            MoneyWire convertedMoney,
            boolean isStale,
            Instant valuationAt,
            Instant retrievedAt) {}

    public record NetWorthResponse(
            @JsonInclude(Include.NON_NULL) UUID calculationRunId,
            DataAvailabilityStatus dataStatus,
            LocalDate snapshotDate,
            String reportingCurrency,
            String completenessStatus,
            List<String> missingCategories,
            String totalAssets,
            String totalLiabilities,
            String netWorthAmount,
            List<NetWorthComponentDto> components,
            FxConversionMetadata fxConversion,
            String disclosure) {

        public NetWorthResponse withCalculationRunId(UUID runId) {
            return new NetWorthResponse(
                    runId,
                    dataStatus,
                    snapshotDate,
                    reportingCurrency,
                    completenessStatus,
                    missingCategories,
                    totalAssets,
                    totalLiabilities,
                    netWorthAmount,
                    components,
                    fxConversion,
                    disclosure);
        }
    }

    public record DashboardOverviewResponse(
            DataAvailabilityStatus dataStatus,
            boolean isPartial,
            LocalDate periodStart,
            LocalDate periodEnd,
            String reportingCurrency,
            boolean isPeriodComplete,
            String coverageDisclosure,
            CashFlowWidgetResponse cashFlowWidget,
            SavingsWidgetResponse savingsWidget,
            PortfolioHeadlineWidget portfolioWidget,
            NetWorthResponse netWorthWidget,
            FxConversionMetadata fxConversion,
            List<FreshnessMetadata> sourceFreshness,
            List<String> failedSources) {}

    public record CashFlowTrendPoint(
            String periodKey,
            LocalDate periodStart,
            LocalDate periodEnd,
            boolean isPeriodComplete,
            String currency,
            String income,
            String expenses,
            String netCashFlow) {}

    public record PortfolioTrendPoint(LocalDate snapshotDate, String currency, String currentValue) {}

    public record PortfolioTrendSeries(DataAvailabilityStatus dataStatus, List<PortfolioTrendPoint> points) {}

    public record TrendsResponse(
            DataAvailabilityStatus dataStatus,
            LocalDate fromDate,
            LocalDate toDate,
            String granularity,
            String reportingCurrency,
            List<CashFlowTrendPoint> cashFlowSeries,
            PortfolioTrendSeries portfolioSeries,
            FxConversionMetadata fxConversion,
            FreshnessMetadata freshness) {}

    public record AllocationBucketDto(
            String key,
            String label,
            boolean isUnclassified,
            String currency,
            String amount,
            String weightPct) {}

    public record AllocationWidgetResponse(
            @JsonInclude(Include.NON_NULL) UUID calculationRunId,
            DataAvailabilityStatus dataStatus,
            String groupBy,
            String reportingCurrency,
            FxConversionMetadata fxConversion,
            String totalValue,
            List<AllocationBucketDto> buckets,
            FreshnessMetadata freshness) {

        public AllocationWidgetResponse withCalculationRunId(UUID runId) {
            return new AllocationWidgetResponse(
                    runId, dataStatus, groupBy, reportingCurrency, fxConversion, totalValue, buckets, freshness);
        }
    }

    public record PeriodWindowMeta(
            String periodYm,
            LocalDate periodStart,
            LocalDate periodEnd,
            boolean isPeriodComplete,
            String coverageDisclosure) {}

    public record CategoryDeltaDto(
            UUID categoryId,
            String categoryName,
            String currentAmount,
            String baselineAmount,
            String absoluteDelta,
            String percentageDelta) {}

    public record CurrencySpendingComparisonDto(
            String currency,
            String currentTotal,
            String baselineTotal,
            String absoluteDelta,
            String percentageDelta,
            List<CategoryDeltaDto> categoryDeltas) {}

    public record SpendingComparisonResponse(
            @JsonInclude(Include.NON_NULL) UUID calculationRunId,
            DataAvailabilityStatus dataStatus,
            PeriodWindowMeta currentPeriod,
            PeriodWindowMeta baselinePeriod,
            List<CurrencySpendingComparisonDto> currencyComparisons,
            CalculationDisclosure calculationDisclosure,
            FreshnessMetadata freshness) {

        public SpendingComparisonResponse withCalculationRunId(UUID runId) {
            return new SpendingComparisonResponse(
                    runId,
                    dataStatus,
                    currentPeriod,
                    baselinePeriod,
                    currencyComparisons,
                    calculationDisclosure,
                    freshness);
        }
    }

    public record FxRateLookupResponse(
            String fxStatus,
            String baseCurrency,
            String quoteCurrency,
            String rate,
            String rateSource,
            Instant effectiveAt,
            Instant retrievedAt,
            String disclosure) {}

    public record InternalPortfolioReturnsResponse(
            UUID calculationRunId,
            DataAvailabilityStatus dataStatus,
            List<Object> currencyReturns,
            FxConversionMetadata fxConversion,
            FreshnessMetadata freshness) {}

    // Internal wire models received from expense-service (/internal/v1/expenses/*)
    public record UpstreamPeriodSummary(
            DataAvailabilityStatus dataStatus,
            LocalDate periodStart,
            LocalDate periodEnd,
            boolean isPeriodComplete,
            String coverageDisclosure,
            List<CurrencyCashFlowTotals> currencyBreakdowns,
            CalculationDisclosure calculationDisclosure) {}

    public record UpstreamCategoryItem(
            UUID categoryId, String categoryName, String amount, String sharePct, int transactionCount) {}

    public record UpstreamCurrencyBreakdownGroup(
            String currency, String totalAmount, List<UpstreamCategoryItem> categories) {}

    public record UpstreamExpenseBreakdown(
            DataAvailabilityStatus dataStatus,
            LocalDate periodStart,
            LocalDate periodEnd,
            boolean isPeriodComplete,
            String coverageDisclosure,
            String txType,
            List<UpstreamCurrencyBreakdownGroup> currencyGroups) {}
}
