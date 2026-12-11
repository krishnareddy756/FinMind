package com.finmind.consent.api;

import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.security.JwtUserContextExtractor;
import com.finmind.common.web.FinMindApiException;
import com.finmind.consent.application.ConsentGovernanceService;
import com.finmind.consent.application.ProviderTokenVaultService;
import com.finmind.consent.domain.ConnectionStatus;
import com.finmind.consent.domain.ConsentRecordEntity;
import com.finmind.consent.domain.ConsentStatus;
import com.finmind.consent.domain.ExternalConnectionEntity;
import com.finmind.consent.domain.ProviderCode;
import com.finmind.consent.domain.ReadOnlyScopePolicy;
import com.finmind.consent.messaging.AuditEventOutboxEmitter;
import com.finmind.consent.repository.ConsentRecordRepository;
import com.finmind.consent.repository.ExternalConnectionRepository;
import com.finmind.consent.security.ServiceToServiceAuthVerifier;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal-only token broker controller (ADR-008 / internal-services.v1.yaml §2.2).
 * Blocked at api-gateway (/internal/** -> 403), requires BOTH verified User RS256 JWT AND strong HMAC-SHA256
 * service-to-service caller authentication allowlisted strictly to portfolio-service.
 * Never returns refresh tokens, KMS DEKs, or KEKs.
 */
@RestController
@RequestMapping("/internal/v1/connections")
public class InternalTokenBrokerController {

    private final ServiceToServiceAuthVerifier serviceAuthVerifier;
    private final ConsentRecordRepository consentRecordRepository;
    private final ExternalConnectionRepository connectionRepository;
    private final ProviderTokenVaultService tokenVaultService;
    private final ConsentGovernanceService consentGovernanceService;
    private final AuditEventOutboxEmitter auditEmitter;
    private final Clock clock;

    public InternalTokenBrokerController(
            ServiceToServiceAuthVerifier serviceAuthVerifier,
            ConsentRecordRepository consentRecordRepository,
            ExternalConnectionRepository connectionRepository,
            ProviderTokenVaultService tokenVaultService,
            ConsentGovernanceService consentGovernanceService,
            AuditEventOutboxEmitter auditEmitter,
            Clock clock) {
        this.serviceAuthVerifier = serviceAuthVerifier;
        this.consentRecordRepository = consentRecordRepository;
        this.connectionRepository = connectionRepository;
        this.tokenVaultService = tokenVaultService;
        this.consentGovernanceService = consentGovernanceService;
        this.auditEmitter = auditEmitter;
        this.clock = clock;
    }

    @PostMapping("/{provider}/access-token")
    public ResponseEntity<AccessTokenBrokerResponse> issueScopedAccessToken(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("provider") String providerSlug,
            @RequestHeader(name = ServiceToServiceAuthVerifier.HEADER_SERVICE_ID, required = false) String serviceId,
            @RequestHeader(name = ServiceToServiceAuthVerifier.HEADER_SERVICE_TIMESTAMP, required = false)
                    String serviceTimestamp,
            @RequestHeader(name = ServiceToServiceAuthVerifier.HEADER_SERVICE_AUTH, required = false)
                    String serviceAuth,
            @Valid @RequestBody AccessTokenBrokerRequest request,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        UUID correlationId = ConsentController.resolveCorrelationId(httpRequest);
        ProviderCode provider = parseProvider(providerSlug);

        String callerService;
        try {
            callerService = serviceAuthVerifier.verifyPortfolioServiceCaller(
                    serviceId, serviceTimestamp, serviceAuth, httpRequest.getMethod(), httpRequest.getRequestURI());
        } catch (FinMindApiException ex) {
            auditEmitter.enqueueAuditEvent(
                    user.userId(),
                    "SYSTEM",
                    "PROVIDER_TOKEN_ACCESS_FAILED",
                    "TOKEN_BROKER",
                    provider.name(),
                    "DENIED",
                    correlationId,
                    Map.of("reason", ex.getErrorCode()));
            throw ex;
        }

        List<String> requiredScopes = ReadOnlyScopePolicy.validateAndNormalize(request.requiredScopes());
        Instant now = clock.instant();

        ExternalConnectionEntity connection = connectionRepository
                .findByUserIdAndProviderCodeAndStatusIn(user.userId(), provider, Set.of(ConnectionStatus.CONNECTED))
                .orElseThrow(() -> {
                    auditEmitter.enqueueAuditEvent(
                            user.userId(),
                            "SYSTEM",
                            "PROVIDER_TOKEN_ACCESS_FAILED",
                            "TOKEN_BROKER",
                            provider.name(),
                            "DENIED",
                            correlationId,
                            Map.of("reason", "NO_CONNECTED_PROVIDER", "callerService", callerService));
                    return new FinMindApiException(
                            HttpStatus.FORBIDDEN,
                            "CONSENT_REQUIRED",
                            "No connected provider account exists for this user.",
                            false);
                });

        ConsentRecordEntity consent = consentRecordRepository
                .findByIdAndUserId(connection.getConsentRecordId(), user.userId())
                .filter(c -> c.getStatus() == ConsentStatus.ACTIVE && c.isEffectiveActive(now))
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.FORBIDDEN,
                        "CONSENT_REQUIRED",
                        "Active read-only consent is required to broker a provider access token.",
                        false));

        if (!Set.copyOf(consent.getGrantedScopes()).containsAll(requiredScopes)) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "CONSENT_REQUIRED",
                    "Requested read-only scopes exceed user's granted consent.",
                    false);
        }

        ProviderTokenVaultService.DecryptedAccessToken decrypted = tokenVaultService
                .decryptAccessToken(user.userId(), connection.getId(), provider, correlationId)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "PROVIDER_RECONNECT_REQUIRED",
                        "Encrypted provider token is unavailable; user reconnection is required.",
                        false));

        if (decrypted.expiresAt() != null && !decrypted.expiresAt().isAfter(now)) {
            throw new FinMindApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "PROVIDER_RECONNECT_REQUIRED",
                    "Provider access token has expired; reconnection is required.",
                    false);
        }

        auditEmitter.enqueueAuditEvent(
                user.userId(),
                "SYSTEM",
                "TOKEN_BROKER_ISSUED",
                "EXTERNAL_CONNECTION",
                connection.getId().toString(),
                "SUCCESS",
                correlationId,
                Map.of("providerCode", provider.name(), "callerService", callerService));

        return ResponseEntity.ok(new AccessTokenBrokerResponse(
                connection.getId(),
                consent.getId(),
                provider,
                decrypted.accessToken(),
                decrypted.expiresAt(),
                consent.getGrantedScopes()));
    }

    @PostMapping("/{provider}/revoke")
    public ResponseEntity<ConsentDtos.RevocationResponse> internalRevokeConnection(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("provider") String providerSlug,
            @RequestHeader(name = ServiceToServiceAuthVerifier.HEADER_SERVICE_ID, required = false) String serviceId,
            @RequestHeader(name = ServiceToServiceAuthVerifier.HEADER_SERVICE_TIMESTAMP, required = false)
                    String serviceTimestamp,
            @RequestHeader(name = ServiceToServiceAuthVerifier.HEADER_SERVICE_AUTH, required = false)
                    String serviceAuth,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        UUID correlationId = ConsentController.resolveCorrelationId(httpRequest);
        serviceAuthVerifier.verifyPortfolioServiceCaller(
                serviceId, serviceTimestamp, serviceAuth, httpRequest.getMethod(), httpRequest.getRequestURI());
        ProviderCode provider = parseProvider(providerSlug);
        return ResponseEntity.ok(consentGovernanceService.disconnectProvider(user, provider, correlationId));
    }

    private static ProviderCode parseProvider(String slug) {
        ProviderCode provider = ProviderCode.fromPathSlug(slug);
        if (provider == null) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Unsupported provider '" + slug + "'.", false);
        }
        return provider;
    }

    public record AccessTokenBrokerRequest(@NotEmpty List<String> requiredScopes) {}

    public record AccessTokenBrokerResponse(
            UUID connectionId,
            UUID consentRecordId,
            ProviderCode providerCode,
            String accessToken,
            Instant expiresAt,
            List<String> grantedScopes) {}
}
