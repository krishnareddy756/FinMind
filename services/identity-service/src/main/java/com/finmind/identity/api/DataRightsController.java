package com.finmind.identity.api;

import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.security.JwtUserContextExtractor;
import com.finmind.common.web.CorrelationIdFilter;
import com.finmind.common.web.FinMindApiException;
import com.finmind.identity.application.DataRightsService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * User Data Rights foundation endpoints (/api/v1/me/export-requests & /api/v1/me/deletion-requests — IAM-06 / M3 Gate 4).
 */
@RestController
@RequestMapping("/api/v1/me")
public class DataRightsController {

    private final DataRightsService dataRightsService;

    public DataRightsController(DataRightsService dataRightsService) {
        this.dataRightsService = dataRightsService;
    }

    @PostMapping("/export-requests")
    public ResponseEntity<DataRightsService.DataRightsRequestResponse> createExportRequest(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @RequestBody(required = false) CreateExportRequest body,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        UUID idempotencyKey = parseRequiredUuid(idempotencyKeyHeader, "Idempotency-Key");
        UUID correlationId = resolveCorrelationId(httpRequest);
        String format = body != null ? body.exportFormat() : "JSON_BUNDLE";
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(dataRightsService.createExportRequest(user, format, idempotencyKey, correlationId));
    }

    @GetMapping("/export-requests")
    public ResponseEntity<DataRightsService.DataRightsRequestListResponse> listExportRequests(
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(dataRightsService.listExportRequests(JwtUserContextExtractor.fromJwt(jwt)));
    }

    @GetMapping("/export-requests/{requestId}")
    public ResponseEntity<DataRightsService.DataRightsRequestResponse> getExportRequest(
            @AuthenticationPrincipal Jwt jwt, @PathVariable("requestId") UUID requestId) {
        return ResponseEntity.ok(dataRightsService.getExportRequest(JwtUserContextExtractor.fromJwt(jwt), requestId));
    }

    @PostMapping("/deletion-requests")
    public ResponseEntity<DataRightsService.DataRightsRequestResponse> createDeletionRequest(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @Valid @RequestBody CreateDeletionRequest body,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        UUID idempotencyKey = parseRequiredUuid(idempotencyKeyHeader, "Idempotency-Key");
        UUID correlationId = resolveCorrelationId(httpRequest);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(dataRightsService.createDeletionRequest(
                        user, body.confirmationText(), body.currentPassword(), idempotencyKey, correlationId));
    }

    @GetMapping("/deletion-requests")
    public ResponseEntity<DataRightsService.DataRightsRequestListResponse> listDeletionRequests(
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(dataRightsService.listDeletionRequests(JwtUserContextExtractor.fromJwt(jwt)));
    }

    @GetMapping("/deletion-requests/{requestId}")
    public ResponseEntity<DataRightsService.DataRightsRequestResponse> getDeletionRequest(
            @AuthenticationPrincipal Jwt jwt, @PathVariable("requestId") UUID requestId) {
        return ResponseEntity.ok(dataRightsService.getDeletionRequest(JwtUserContextExtractor.fromJwt(jwt), requestId));
    }

    private static UUID parseRequiredUuid(String raw, String headerName) {
        if (raw == null || raw.isBlank()) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", headerName + " header (UUID) is required.", false);
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", headerName + " header must be a valid UUID.", false);
        }
    }

    private static UUID resolveCorrelationId(HttpServletRequest request) {
        String raw = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (raw == null || raw.isBlank()) {
            raw = request.getHeader(CorrelationIdFilter.HEADER_NAME);
        }
        if (raw != null && !raw.isBlank()) {
            try {
                return UUID.fromString(raw.trim());
            } catch (IllegalArgumentException ignored) {
                // fall through
            }
        }
        return UUID.randomUUID();
    }

    public record CreateExportRequest(String exportFormat) {}

    public record CreateDeletionRequest(@NotBlank String confirmationText, String currentPassword) {}
}
