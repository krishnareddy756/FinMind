package com.finmind.consent.api;

import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.security.JwtUserContextExtractor;
import com.finmind.common.web.CorrelationIdFilter;
import com.finmind.common.web.FinMindApiException;
import com.finmind.consent.application.ConsentGovernanceService;
import com.finmind.consent.domain.ConsentStatus;
import com.finmind.consent.domain.ProviderCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/consents")
public class ConsentController {

    private final ConsentGovernanceService consentGovernanceService;

    public ConsentController(ConsentGovernanceService consentGovernanceService) {
        this.consentGovernanceService = consentGovernanceService;
    }

    @GetMapping
    public ResponseEntity<ConsentDtos.ConsentListResponse> listConsents(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(name = "providerCode", required = false) ProviderCode providerCode,
            @RequestParam(name = "status", required = false) ConsentStatus status) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        return ResponseEntity.ok(consentGovernanceService.listConsents(user, providerCode, status));
    }

    @PostMapping
    public ResponseEntity<ConsentDtos.ConsentRecordDto> grantConsent(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @Valid @RequestBody ConsentDtos.GrantConsentRequest request,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        UUID idempotencyKey = parseRequiredUuidHeader(idempotencyKeyHeader, "Idempotency-Key");
        UUID correlationId = resolveCorrelationId(httpRequest);
        ConsentDtos.ConsentRecordDto created =
                consentGovernanceService.grantConsent(user, request, idempotencyKey, correlationId);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/history")
    public ResponseEntity<ConsentDtos.ConsentHistoryPageResponse> listConsentHistory(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(name = "providerCode", required = false) ProviderCode providerCode,
            @RequestParam(name = "limit", defaultValue = "25") int limit,
            @RequestParam(name = "cursor", required = false) String cursor) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        return ResponseEntity.ok(consentGovernanceService.listConsentHistory(user, providerCode, limit, cursor));
    }

    @DeleteMapping("/{consentId}")
    public ResponseEntity<ConsentDtos.RevocationResponse> revokeConsent(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("consentId") UUID consentId,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        UUID correlationId = resolveCorrelationId(httpRequest);
        return ResponseEntity.ok(consentGovernanceService.revokeConsent(user, consentId, correlationId));
    }

    private static UUID parseRequiredUuidHeader(String raw, String headerName) {
        if (raw == null || raw.isBlank()) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    headerName + " header (UUID) is required.",
                    false);
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    headerName + " header must be a valid UUID.",
                    false);
        }
    }

    static UUID resolveCorrelationId(HttpServletRequest request) {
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
}
