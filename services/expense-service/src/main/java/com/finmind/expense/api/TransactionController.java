package com.finmind.expense.api;

import com.finmind.expense.domain.ExpenseApiErrors;
import com.finmind.expense.api.ExpenseDtos.CreateTransactionRequest;
import com.finmind.expense.api.ExpenseDtos.TransactionDto;
import com.finmind.expense.api.ExpenseDtos.TransactionExportJsonResponse;
import com.finmind.expense.api.ExpenseDtos.TransactionListResponse;
import com.finmind.expense.application.TransactionService;
import com.finmind.expense.domain.TransactionSourceType;
import com.finmind.expense.domain.TransactionType;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/transactions")
public class TransactionController {

    private final TransactionService transactionService;

    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @PostMapping
    public ResponseEntity<TransactionDto> createTransaction(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @Valid @RequestBody CreateTransactionRequest request) {
        UUID userId = CategoryController.requireUserId(jwt);
        UUID idempotencyKey = parseOptionalUuidHeader(idempotencyKeyHeader, "Idempotency-Key");
        TransactionDto created = transactionService.createTransaction(userId, request, idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.ETAG, "W/\"" + created.version() + "\"")
                .body(created);
    }

    @GetMapping
    public ResponseEntity<TransactionListResponse> listTransactions(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) TransactionType txType,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) TransactionSourceType sourceType,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "transactionDate:desc") String sort,
            @RequestParam(defaultValue = "25") Integer limit,
            @RequestParam(required = false) String cursor) {
        UUID userId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(transactionService.listTransactions(
                userId, fromDate, toDate, categoryId, txType, currency, sourceType, q, sort, limit, cursor));
    }

    @GetMapping("/export")
    public ResponseEntity<?> exportTransactions(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "CSV") String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) TransactionType txType) {
        UUID userId = CategoryController.requireUserId(jwt);
        String fmt = format.trim().toUpperCase(Locale.ROOT);
        List<TransactionDto> items =
                transactionService.listAllForExport(userId, fromDate, toDate, categoryId, txType);
        if ("JSON".equals(fmt)) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new TransactionExportJsonResponse(items));
        }
        if ("CSV".equals(fmt)) {
            String csv = transactionService.renderExportCsv(items);
            return ResponseEntity.ok()
                    .header(
                            HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.attachment().filename("finmind-transactions.csv").build().toString())
                    .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                    .body(csv);
        }
        throw ExpenseApiErrors.of(
                HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "format must be CSV or JSON.");
    }

    @GetMapping("/{transactionId}")
    public ResponseEntity<TransactionDto> getTransaction(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID transactionId) {
        UUID userId = CategoryController.requireUserId(jwt);
        TransactionDto dto = transactionService.getTransaction(userId, transactionId);
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, "W/\"" + dto.version() + "\"")
                .body(dto);
    }

    @PatchMapping("/{transactionId}")
    public ResponseEntity<TransactionDto> updateTransaction(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID transactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestBody JsonNode patchBody) {
        UUID userId = CategoryController.requireUserId(jwt);
        TransactionDto updated = transactionService.updateTransaction(
                userId, transactionId, patchBody, CategoryController.parseIfMatch(ifMatch));
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, "W/\"" + updated.version() + "\"")
                .body(updated);
    }

    @DeleteMapping("/{transactionId}")
    public ResponseEntity<Void> deleteTransaction(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID transactionId) {
        UUID userId = CategoryController.requireUserId(jwt);
        transactionService.deleteTransaction(userId, transactionId);
        return ResponseEntity.noContent().build();
    }

    static UUID parseOptionalUuidHeader(String raw, String headerName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", headerName + " header must be a valid UUID.");
        }
    }
}
