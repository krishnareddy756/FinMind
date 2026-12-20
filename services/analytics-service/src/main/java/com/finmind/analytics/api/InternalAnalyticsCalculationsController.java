package com.finmind.analytics.api;

import com.finmind.analytics.api.AnalyticsDtos.*;
import com.finmind.analytics.application.AnalyticsApplicationService;
import com.finmind.analytics.application.AnalyticsApplicationService.DateWindow;
import com.finmind.analytics.application.DeterministicFinanceCalculator;
import com.finmind.common.finance.FinancialWireModels.*;
import com.finmind.common.finance.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Audited internal deterministic calculation endpoints for AI CFO and downstream services
 * (contracts/openapi/internal-services.v1.yaml, AI-11, BR-09, AC-17).
 * Persists an immutable calculation_runs trace row per invocation and returns calculationRunId.
 */
@RestController
@RequestMapping("/internal/v1/analytics/calculations")
public class InternalAnalyticsCalculationsController {

    private final AnalyticsApplicationService analyticsService;
    private final Clock clock;

    public InternalAnalyticsCalculationsController(AnalyticsApplicationService analyticsService, Clock clock) {
        this.analyticsService = analyticsService;
        this.clock = clock;
    }

    @GetMapping("/savings-rate")
    public ResponseEntity<SavingsWidgetResponse> calcSavingsRate(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String reportingCurrency) {
        UUID userId = DashboardAnalyticsController.requireUserId(jwt);
        DateWindow window = analyticsService.resolveExplicitWindow(fromDate, toDate);
        SavingsWidgetResponse result = analyticsService.getSavings(userId, window, reportingCurrency);

        UUID runId = analyticsService.recordCalculationRun(
                userId,
                "SAVINGS_RATE",
                DeterministicFinanceCalculator.FORMULA_SAVINGS_GATED_OQ26,
                window.startDate(),
                window.endDate(),
                result.reportingCurrency(),
                Map.of("fromDate", window.startDate().toString(), "toDate", window.endDate().toString()),
                Map.of("dataStatus", result.dataStatus().name(), "pendingRuleRef", "OQ-26"));
        return ResponseEntity.ok(result.withCalculationRunId(runId));
    }

    @GetMapping("/cash-flow")
    public ResponseEntity<CashFlowWidgetResponse> calcCashFlow(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String reportingCurrency) {
        UUID userId = DashboardAnalyticsController.requireUserId(jwt);
        DateWindow window = analyticsService.resolveExplicitWindow(fromDate, toDate);
        CashFlowWidgetResponse result =
                analyticsService.getCashFlow(userId, jwt.getTokenValue(), window, reportingCurrency);

        UUID runId = analyticsService.recordCalculationRun(
                userId,
                "CASH_FLOW",
                DeterministicFinanceCalculator.FORMULA_CASH_FLOW_V1,
                window.startDate(),
                window.endDate(),
                result.reportingCurrency(),
                Map.of("fromDate", window.startDate().toString(), "toDate", window.endDate().toString()),
                Map.of(
                        "dataStatus", result.dataStatus().name(),
                        "currencyCount", result.totalsByCurrency().size(),
                        "totalsByCurrency", result.totalsByCurrency()));
        return ResponseEntity.ok(result.withCalculationRunId(runId));
    }

    @GetMapping("/period-comparison")
    public ResponseEntity<SpendingComparisonResponse> calcPeriodComparison(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String currentPeriodYm,
            @RequestParam(required = false) String baselinePeriodYm,
            @RequestParam(required = false) String currency) {
        UUID userId = DashboardAnalyticsController.requireUserId(jwt);
        SpendingComparisonResponse result = analyticsService.getSpendingComparison(
                userId, jwt.getTokenValue(), currentPeriodYm, baselinePeriodYm, currency);

        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("currentPeriodYm", result.currentPeriod().periodYm());
        inputs.put("baselinePeriodYm", result.baselinePeriod().periodYm());
        if (currency != null) {
            inputs.put("currency", currency);
        }

        UUID runId = analyticsService.recordCalculationRun(
                userId,
                "MOM_COMPARISON",
                DeterministicFinanceCalculator.FORMULA_MOM_EXPENSE_V1,
                result.currentPeriod().periodStart(),
                result.currentPeriod().periodEnd(),
                currency != null && !currency.isBlank() ? currency : Money.DEFAULT_CURRENCY,
                inputs,
                Map.of(
                        "dataStatus", result.dataStatus().name(),
                        "currencyComparisons", result.currencyComparisons()));
        return ResponseEntity.ok(result.withCalculationRunId(runId));
    }

    @GetMapping("/portfolio-allocation")
    public ResponseEntity<AllocationWidgetResponse> calcPortfolioAllocation(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "ASSET_CLASS") String groupBy,
            @RequestParam(required = false) String reportingCurrency) {
        UUID userId = DashboardAnalyticsController.requireUserId(jwt);
        AllocationWidgetResponse result = analyticsService.getAllocation(userId, groupBy, reportingCurrency);

        UUID runId = analyticsService.recordCalculationRun(
                userId,
                "PORTFOLIO_ALLOCATION",
                DeterministicFinanceCalculator.FORMULA_PORTFOLIO_UNAVAILABLE,
                null,
                null,
                result.reportingCurrency(),
                Map.of("groupBy", result.groupBy()),
                Map.of("dataStatus", result.dataStatus().name()));
        return ResponseEntity.ok(result.withCalculationRunId(runId));
    }

    @GetMapping("/portfolio-returns")
    public ResponseEntity<InternalPortfolioReturnsResponse> calcPortfolioReturns(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String reportingCurrency) {
        UUID userId = DashboardAnalyticsController.requireUserId(jwt);
        String curr = AnalyticsApplicationService.normalizeCurrency(reportingCurrency);
        Instant now = clock.instant();

        UUID runId = analyticsService.recordCalculationRun(
                userId,
                "PORTFOLIO_RETURNS",
                DeterministicFinanceCalculator.FORMULA_PORTFOLIO_UNAVAILABLE,
                null,
                null,
                curr,
                Map.of("reportingCurrency", curr),
                Map.of("dataStatus", DataAvailabilityStatus.UNAVAILABLE.name()));

        FreshnessMetadata freshness = new FreshnessMetadata(
                "portfolio-service",
                DataAvailabilityStatus.UNAVAILABLE,
                false,
                null,
                now,
                null,
                DelayClass.NOT_APPLICABLE,
                "Portfolio provider integration is gated pending M6 / OQ-36.");
        return ResponseEntity.ok(new InternalPortfolioReturnsResponse(
                runId,
                DataAvailabilityStatus.UNAVAILABLE,
                List.of(),
                new FxConversionMetadata(FxStatus.SINGLE_CURRENCY_NO_FX_NEEDED, curr, List.of(), null),
                freshness));
    }

    @GetMapping("/net-worth-components")
    public ResponseEntity<NetWorthResponse> calcNetWorthComponents(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String reportingCurrency) {
        UUID userId = DashboardAnalyticsController.requireUserId(jwt);
        NetWorthResponse result = analyticsService.getNetWorth(userId, reportingCurrency);

        UUID runId = analyticsService.recordCalculationRun(
                userId,
                "NET_WORTH_COMPONENTS",
                DeterministicFinanceCalculator.FORMULA_NET_WORTH_PARTIAL,
                result.snapshotDate(),
                result.snapshotDate(),
                result.reportingCurrency(),
                Map.of("reportingCurrency", result.reportingCurrency()),
                Map.of("dataStatus", result.dataStatus().name(), "completenessStatus", result.completenessStatus()));
        return ResponseEntity.ok(result.withCalculationRunId(runId));
    }
}
