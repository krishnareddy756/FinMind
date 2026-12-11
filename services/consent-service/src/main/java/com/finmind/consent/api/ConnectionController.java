package com.finmind.consent.api;

import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.security.JwtUserContextExtractor;
import com.finmind.common.web.FinMindApiException;
import com.finmind.consent.application.ConsentGovernanceService;
import com.finmind.consent.application.OAuthAuthorizationService;
import com.finmind.consent.domain.ProviderCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/connections")
public class ConnectionController {

    private final ConsentGovernanceService consentGovernanceService;
    private final OAuthAuthorizationService oauthAuthorizationService;

    public ConnectionController(
            ConsentGovernanceService consentGovernanceService,
            OAuthAuthorizationService oauthAuthorizationService) {
        this.consentGovernanceService = consentGovernanceService;
        this.oauthAuthorizationService = oauthAuthorizationService;
    }

    @GetMapping
    public ResponseEntity<ConsentDtos.ExternalConnectionListResponse> listConnections(
            @AuthenticationPrincipal Jwt jwt) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        return ResponseEntity.ok(consentGovernanceService.listConnections(user));
    }

    @GetMapping("/{provider}/status")
    public ResponseEntity<ConsentDtos.ExternalConnectionSummaryDto> getConnectionStatus(
            @AuthenticationPrincipal Jwt jwt, @PathVariable("provider") String providerSlug) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        ProviderCode provider = parseProvider(providerSlug);
        return ResponseEntity.ok(consentGovernanceService.getConnectionStatus(user, provider));
    }

    @PostMapping("/{provider}/initiate")
    public ResponseEntity<ConsentDtos.InitiateConnectionResponse> initiateProviderConnection(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("provider") String providerSlug,
            @Valid @RequestBody ConsentDtos.InitiateConnectionRequest request,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        ProviderCode provider = parseProvider(providerSlug);
        UUID correlationId = ConsentController.resolveCorrelationId(httpRequest);
        return ResponseEntity.ok(oauthAuthorizationService.initiate(user, provider, request, correlationId));
    }

    @PostMapping("/{provider}/callback")
    public ResponseEntity<ConsentDtos.ExternalConnectionSummaryDto> completeProviderConnection(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("provider") String providerSlug,
            @Valid @RequestBody ConsentDtos.CompleteConnectionRequest request,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        ProviderCode provider = parseProvider(providerSlug);
        UUID correlationId = ConsentController.resolveCorrelationId(httpRequest);
        return ResponseEntity.ok(oauthAuthorizationService.completeCallback(user, provider, request, correlationId));
    }

    @DeleteMapping("/{provider}")
    public ResponseEntity<ConsentDtos.RevocationResponse> disconnectProvider(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("provider") String providerSlug,
            HttpServletRequest httpRequest) {
        CurrentUserContext user = JwtUserContextExtractor.fromJwt(jwt);
        ProviderCode provider = parseProvider(providerSlug);
        UUID correlationId = ConsentController.resolveCorrelationId(httpRequest);
        return ResponseEntity.ok(consentGovernanceService.disconnectProvider(user, provider, correlationId));
    }

    private static ProviderCode parseProvider(String slug) {
        ProviderCode provider = ProviderCode.fromPathSlug(slug);
        if (provider == null) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Unsupported external provider '" + slug + "'.",
                    false);
        }
        return provider;
    }
}
