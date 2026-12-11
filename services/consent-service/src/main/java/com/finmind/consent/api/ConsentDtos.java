package com.finmind.consent.api;

import com.finmind.consent.domain.ConsentActorType;
import com.finmind.consent.domain.ConsentEventAction;
import com.finmind.consent.domain.ConsentPurpose;
import com.finmind.consent.domain.ConsentStatus;
import com.finmind.consent.domain.ProviderCode;
import com.finmind.consent.domain.ProviderRevokeStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Public Consent & Connections DTOs matching contracts/openapi/public-consent.v1.yaml.
 * Zero OAuth tokens, refresh tokens, KMS DEKs, or PKCE verifiers ever appear in any DTO (AC-15).
 */
public final class ConsentDtos {

    private ConsentDtos() {}

    public record GrantConsentRequest(
            @NotNull ProviderCode providerCode,
            @NotNull ConsentPurpose purpose,
            @NotBlank @Size(min = 1, max = 32) String consentVersion,
            @NotEmpty List<String> requestedScopes) {}

    public record ConsentRecordDto(
            UUID id,
            ProviderCode providerCode,
            ConsentPurpose purpose,
            String consentVersion,
            List<String> grantedScopes,
            ConsentStatus status,
            Instant grantedAt,
            Instant expiresAt,
            Instant revokedAt,
            long version) {}

    public record ConsentListResponse(List<ConsentRecordDto> items) {}

    public record ConsentHistoryEntryDto(
            UUID id,
            UUID consentRecordId,
            ConsentEventAction eventAction,
            String consentVersion,
            List<String> scopesSnapshot,
            ConsentActorType actorType,
            UUID correlationId,
            Instant createdAt) {}

    public record CursorPageMeta(String nextCursor, boolean hasMore, int limit) {}

    public record ConsentHistoryPageResponse(List<ConsentHistoryEntryDto> items, CursorPageMeta page) {}

    public record ExternalConnectionSummaryDto(
            UUID connectionId,
            ProviderCode providerCode,
            String providerGateStatus,
            String status,
            UUID consentRecordId,
            List<String> grantedScopes,
            Instant connectedAt,
            Instant lastTokenRefreshAt,
            Instant disconnectedAt,
            String lastErrorCode) {}

    public record ExternalConnectionListResponse(List<ExternalConnectionSummaryDto> items) {}

    public record InitiateConnectionRequest(
            @NotNull UUID consentRecordId,
            @Size(max = 128) @Pattern(regexp = "^/[a-zA-Z0-9/_-]*$") String returnPath,
            @Size(max = 512) String redirectUri) {}

    public record InitiateConnectionResponse(
            UUID connectionId,
            ProviderCode providerCode,
            String authorizationUrl,
            String state,
            List<String> requestedScopes,
            Instant expiresAt) {}

    public record CompleteConnectionRequest(
            @NotBlank @Size(min = 1, max = 1024) String code,
            @NotBlank @Size(min = 16, max = 256) String state) {}

    public record RevocationResponse(
            UUID consentId,
            ProviderCode providerCode,
            String status,
            Instant revokedAt,
            Instant disconnectedAt,
            boolean tokenPurged,
            ProviderRevokeStatus providerRevokeStatus,
            String cleanupPolicyRef) {}
}
