package com.finmind.expense.api;

import com.finmind.expense.domain.ExpenseApiErrors;
import com.finmind.expense.api.ExpenseDtos.*;
import com.finmind.expense.application.CsvImportService;
import com.finmind.expense.domain.StagedRowStatus;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * FinMind M4 two-step CSV statement staging, preview, explicit commit, and rejection report endpoints.
 */
@RestController
@RequestMapping("/api/v1/imports")
public class ImportController {

    private static final MediaType CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final CsvImportService csvImportService;

    public ImportController(CsvImportService csvImportService) {
        this.csvImportService = csvImportService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportBatchDto> uploadImportFile(
            @AuthenticationPrincipal Jwt jwt, @RequestPart("file") MultipartFile file) {
        UUID finmindUserId = CategoryController.requireUserId(jwt);
        ImportBatchDto batch = csvImportService.uploadCsv(finmindUserId, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(batch);
    }

    @GetMapping
    public ResponseEntity<ImportBatchListResponse> listImportBatches(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "20") Integer limit) {
        UUID finmindUserId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(csvImportService.listBatches(finmindUserId, limit));
    }

    @GetMapping("/{importId}")
    public ResponseEntity<ImportBatchDto> getImportBatch(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID importId) {
        UUID finmindUserId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(csvImportService.getBatch(finmindUserId, importId));
    }

    @PutMapping("/{importId}/mapping")
    public ResponseEntity<ImportBatchDto> configureImportMapping(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID importId,
            @Valid @RequestBody ImportMappingRequest mappingBody) {
        UUID finmindUserId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(csvImportService.configureMappingAndStage(finmindUserId, importId, mappingBody));
    }

    @GetMapping("/{importId}/preview")
    public ResponseEntity<ImportPreviewResponse> getImportPreview(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID importId,
            @RequestParam(required = false) StagedRowStatus rowStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        UUID finmindUserId = CategoryController.requireUserId(jwt);
        return ResponseEntity.ok(csvImportService.getPreview(finmindUserId, importId, rowStatus, page, size));
    }

    @PostMapping("/{importId}/commit")
    public ResponseEntity<ImportCommitResponse> commitImportBatch(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID importId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @Valid @RequestBody ImportCommitRequest commitBody) {
        UUID finmindUserId = CategoryController.requireUserId(jwt);
        UUID idempotencyUuid = TransactionController.parseOptionalUuidHeader(idempotencyKeyHeader, "Idempotency-Key");
        return ResponseEntity.ok(
                csvImportService.commitImportBatch(finmindUserId, importId, idempotencyUuid, commitBody));
    }

    @GetMapping("/{importId}/rejections")
    public ResponseEntity<?> downloadImportRejections(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID importId,
            @RequestParam(defaultValue = "CSV") String format) {
        UUID finmindUserId = CategoryController.requireUserId(jwt);
        String requestedFormat = format.trim().toUpperCase(Locale.ROOT);
        if ("JSON".equals(requestedFormat)) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ImportRejectionsJsonResponse(csvImportService.listRejections(finmindUserId, importId)));
        }
        if ("CSV".equals(requestedFormat)) {
            String attachmentHeader = "attachment; filename=\"finmind-import-" + importId + "-rejections.csv\"";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, attachmentHeader)
                    .contentType(CSV_UTF8)
                    .body(csvImportService.renderRejectionsCsv(finmindUserId, importId));
        }
        throw ExpenseApiErrors.of(
                HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "format must be CSV or JSON.");
    }
}
