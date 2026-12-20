package com.finmind.expense.api;

import com.finmind.expense.api.BudgetSummaryDtos.*;
import com.finmind.expense.application.BudgetService;
import com.finmind.expense.application.ExpenseSummaryService;
import com.finmind.expense.application.ExpenseSummaryService.ResolvedDateRange;
import com.finmind.expense.domain.TransactionType;
import java.time.LocalDate;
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
 * Authoritative internal read-only endpoints for analytics-service and ai-cfo-service
 * (contracts/openapi/internal-services.v1.yaml, A-GW-05, BR-01).
 * Blocked at api-gateway; derives userId exclusively from propagated RS256 User JWT subject.
 */
@RestController
@RequestMapping("/internal/v1/expenses")
public class InternalExpenseController {

    private final ExpenseSummaryService summaryService;
    private final BudgetService budgetService;

    public InternalExpenseController(ExpenseSummaryService summaryService, BudgetService budgetService) {
        this.summaryService = summaryService;
        this.budgetService = budgetService;
    }

    @GetMapping("/period-summary")
    public ResponseEntity<ExpensePeriodSummaryResponse> getInternalPeriodSummary(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        UUID userId = CategoryController.requireUserId(jwt);
        ResolvedDateRange range = summaryService.resolveExplicitRange(fromDate, toDate);
        return ResponseEntity.ok(summaryService.computePeriodSummary(userId, range));
    }

    @GetMapping("/category-breakdown")
    public ResponseEntity<ExpenseBreakdownResponse> getInternalCategoryBreakdown(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "EXPENSE") String txType,
            @RequestParam(required = false) String currency) {
        UUID userId = CategoryController.requireUserId(jwt);
        ResolvedDateRange range = summaryService.resolveExplicitRange(fromDate, toDate);
        return ResponseEntity.ok(summaryService.computeCategoryBreakdown(userId, range, txType, currency));
    }

    @GetMapping("/budget-status")
    public ResponseEntity<BudgetStatusResponse> getInternalBudgetStatus(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String periodYm) {
        UUID userId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(budgetService.getBudgetStatus(userId, periodYm));
    }

    @GetMapping("/transactions")
    public ResponseEntity<InternalBoundedTransactionsResponse> getInternalBoundedTransactions(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) TransactionType txType,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "15") Integer limit) {
        UUID userId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(
                summaryService.listBoundedTransactions(userId, fromDate, toDate, categoryId, txType, q, limit));
    }
}
