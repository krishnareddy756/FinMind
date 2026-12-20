package com.finmind.expense.api;

import com.finmind.expense.api.BudgetSummaryDtos.*;
import com.finmind.expense.application.BudgetService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/budgets")
public class BudgetController {

    private final BudgetService budgetService;

    public BudgetController(BudgetService budgetService) {
        this.budgetService = budgetService;
    }

    @GetMapping
    public ResponseEntity<BudgetListResponse> listBudgets(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String periodYm) {
        UUID userId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(budgetService.listBudgets(userId, periodYm));
    }

    @PostMapping
    public ResponseEntity<BudgetDto> createBudget(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @Valid @RequestBody CreateBudgetRequest request) {
        UUID userId = CategoryController.requireUserId(jwt);
        UUID idempotencyKey = TransactionController.parseOptionalUuidHeader(idempotencyKeyHeader, "Idempotency-Key");
        BudgetDto created = budgetService.createBudget(userId, request, idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.ETAG, "W/\"" + created.version() + "\"")
                .body(created);
    }

    @GetMapping("/status")
    public ResponseEntity<BudgetStatusResponse> getBudgetStatus(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String periodYm) {
        UUID userId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(budgetService.getBudgetStatus(userId, periodYm));
    }

    @PatchMapping("/{budgetId}")
    public ResponseEntity<BudgetDto> updateBudget(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID budgetId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateBudgetRequest request) {
        UUID userId = CategoryController.requireUserId(jwt);
        BudgetDto updated =
                budgetService.updateBudget(userId, budgetId, request, CategoryController.parseIfMatch(ifMatch));
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, "W/\"" + updated.version() + "\"")
                .body(updated);
    }

    @DeleteMapping("/{budgetId}")
    public ResponseEntity<Void> deleteBudget(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID budgetId) {
        UUID userId = CategoryController.requireUserId(jwt);
        budgetService.deleteBudget(userId, budgetId);
        return ResponseEntity.noContent().build();
    }
}
