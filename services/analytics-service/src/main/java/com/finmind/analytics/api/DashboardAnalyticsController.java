package com.finmind.analytics.api;

import com.finmind.analytics.api.AnalyticsDtos.*;
import com.finmind.analytics.application.AnalyticsApplicationService;
import com.finmind.analytics.application.AnalyticsApplicationService.DateWindow;
import com.finmind.analytics.domain.AnalyticsApiErrors;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authoritative public Dashboard and Deterministic Analytics endpoints
 * (contracts/openapi/public-analytics.v1.yaml, DASH-01..08, EXP-10, BR-05, BR-09, BR-15).
 */
@RestController
@RequestMapping("/api/v1")
public class DashboardAnalyticsController {

    private final AnalyticsApplicationService analyticsService;

    public DashboardAnalyticsController(AnalyticsApplicationService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/dashboard/overview")
    public ResponseEntity<DashboardOverviewResponse> getDashboardOverview(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String periodYm,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String reportingCurrency) {
        UUID userId = requireUserId(jwt);
        DateWindow window = analyticsService.resolveDashboardWindow(periodYm, fromDate, toDate);
        return ResponseEntity.ok(
                analyticsService.getDashboardOverview(userId, jwt.getTokenValue(), window, reportingCurrency));
    }

    @GetMapping("/dashboard/cash-flow")
    public ResponseEntity<CashFlowWidgetResponse> getDashboardCashFlow(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String periodYm,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String reportingCurrency) {
        UUID userId = requireUserId(jwt);
        DateWindow window = analyticsService.resolveDashboardWindow(periodYm, fromDate, toDate);
        return ResponseEntity.ok(analyticsService.getCashFlow(userId, jwt.getTokenValue(), window, reportingCurrency));
    }

    @GetMapping("/dashboard/savings")
    public ResponseEntity<SavingsWidgetResponse> getDashboardSavings(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String periodYm,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String reportingCurrency) {
        UUID userId = requireUserId(jwt);
        DateWindow window = analyticsService.resolveDashboardWindow(periodYm, fromDate, toDate);
        return ResponseEntity.ok(analyticsService.getSavings(userId, window, reportingCurrency));
    }

    @GetMapping("/dashboard/trends")
    public ResponseEntity<TrendsResponse> getDashboardTrends(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "MONTHLY") String granularity,
            @RequestParam(required = false) String reportingCurrency) {
        UUID userId = requireUserId(jwt);
        return ResponseEntity.ok(analyticsService.getTrends(
                userId, jwt.getTokenValue(), fromDate, toDate, granularity, reportingCurrency));
    }

    @GetMapping("/dashboard/allocation")
    public ResponseEntity<AllocationWidgetResponse> getDashboardAllocation(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "ASSET_CLASS") String groupBy,
            @RequestParam(required = false) String reportingCurrency) {
        UUID userId = requireUserId(jwt);
        return ResponseEntity.ok(analyticsService.getAllocation(userId, groupBy, reportingCurrency));
    }

    @GetMapping("/dashboard/net-worth")
    public ResponseEntity<NetWorthResponse> getDashboardNetWorth(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String reportingCurrency) {
        UUID userId = requireUserId(jwt);
        return ResponseEntity.ok(analyticsService.getNetWorth(userId, reportingCurrency));
    }

    @GetMapping("/analytics/spending-comparison")
    public ResponseEntity<SpendingComparisonResponse> getSpendingComparison(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String currentPeriodYm,
            @RequestParam(required = false) String baselinePeriodYm,
            @RequestParam(required = false) String currency) {
        UUID userId = requireUserId(jwt);
        return ResponseEntity.ok(analyticsService.getSpendingComparison(
                userId, jwt.getTokenValue(), currentPeriodYm, baselinePeriodYm, currency));
    }

    @GetMapping("/analytics/fx-rates")
    public ResponseEntity<FxRateLookupResponse> getFxRate(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String baseCurrency,
            @RequestParam(required = false) String quoteCurrency) {
        requireUserId(jwt);
        return ResponseEntity.ok(analyticsService.lookupFxRate(baseCurrency, quoteCurrency));
    }

    static UUID requireUserId(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Valid bearer access token is required.");
        }
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException ex) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "JWT subject is not a valid user UUID.");
        }
    }
}
