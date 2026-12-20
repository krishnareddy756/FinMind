package com.finmind.expense.api;

import com.finmind.expense.api.BudgetSummaryDtos.ExpenseBreakdownResponse;
import com.finmind.expense.api.BudgetSummaryDtos.ExpensePeriodSummaryResponse;
import com.finmind.expense.application.ExpenseSummaryService;
import com.finmind.expense.application.ExpenseSummaryService.ResolvedDateRange;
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

@RestController
@RequestMapping("/api/v1/expenses")
public class ExpenseSummaryController {

    private final ExpenseSummaryService summaryService;

    public ExpenseSummaryController(ExpenseSummaryService summaryService) {
        this.summaryService = summaryService;
    }

    @GetMapping("/summary")
    public ResponseEntity<ExpensePeriodSummaryResponse> getPeriodSummary(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String periodYm,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        UUID userId = CategoryController.requireUserId(jwt);
        ResolvedDateRange range = summaryService.resolvePublicRange(periodYm, fromDate, toDate);
        return ResponseEntity.ok(summaryService.computePeriodSummary(userId, range));
    }

    @GetMapping("/breakdown")
    public ResponseEntity<ExpenseBreakdownResponse> getCategoryBreakdown(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String periodYm,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "EXPENSE") String txType,
            @RequestParam(required = false) String currency) {
        UUID userId = CategoryController.requireUserId(jwt);
        ResolvedDateRange range = summaryService.resolvePublicRange(periodYm, fromDate, toDate);
        return ResponseEntity.ok(summaryService.computeCategoryBreakdown(userId, range, txType, currency));
    }
}
