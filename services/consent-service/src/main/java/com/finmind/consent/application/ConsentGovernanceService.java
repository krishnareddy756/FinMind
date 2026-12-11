package com.finmind.consent.application;

import com.finmind.common.messaging.EventEnvelope;
import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.web.FinMindApiException;
import com.finmind.consent.api.ConsentDtos;
import com.finmind.consent.config.ConsentPolicyProperties;
import com.finmind.consent.domain.ConnectionStatus;
import com.finmind.consent.domain.ConsentActorType;
import com.finmind.consent.domain.ConsentEventAction;
import com.finmind.consent.domain.ConsentHistoryEntity;
import com.finmind.consent.domain.ConsentRecordEntity;
import com.finmind.consent.domain.ConsentStatus;
import com.finmind.consent.domain.ExternalConnectionEntity;
import com.finmind.consent.domain.OutboxEventEntity;
import com.finmind.consent.domain.ProviderCode;
import com.finmind.consent.domain.ProviderRevokeStatus;
import com.finmind.consent.domain.ReadOnlyScopePolicy;
import com.finmind.consent.messaging.AuditEventOutboxEmitter;
import com.finmind.consent.repository.ConsentHistoryRepository;
import com.finmind.consent.repository.ConsentRecordRepository;
import com.finmind.consent.repository.ExternalConnectionRepository;
import com.finmind.consent.repository.OutboxEventRepository;
import com.github.f4b6a3.uuid.UuidCreator;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Core Consent Governance & Provider Gate application service (IAM-07, BR-01..03, MCP-03, AC-07, AC-18).
 * Strictly user-scoped from verified JWT subject; never trusts client-supplied user identifiers.
 */
@Service
public class ConsentGovernanceService {

    public static final String EVENT_CONSENT_REVOKED_V1 = "consent.revoked.v1";
    public static final String CLEANUP_POLICY_PENDING_OQ_38 = "PENDING_OQ_38_POLICY";
    public static final String CLEANUP_POLICY_REF_OQ_38 = "OQ-38";
    private static final Set<ConnectionStatus> ACTIVE_CONNECTION_STATUSES =
            EnumSet.of(ConnectionStatus.PENDING_AUTH, ConnectionStatus.CONNECTED, ConnectionStatus.REFRESH_REQUIRED);

    private static final Logger log = LoggerFactory.getLogger(ConsentGovernanceService.class);

    private final ConsentRecordRepository consentRecordRepository;
    private final ConsentHistoryRepository consentHistoryRepository;
    private final ExternalConnectionRepository externalConnectionRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ProviderTokenVaultService tokenVaultService;
    private final AuditEventOutboxEmitter auditEmitter;
    private final ConsentPolicyProperties properties;
    private final Clock clock;
    private final JsonMapper jsonMapper;

    public ConsentGovernanceService(
            ConsentRecordRepository consentRecordRepository,
            ConsentHistoryRepository consentHistoryRepository,
            ExternalConnectionRepository externalConnectionRepository,
            OutboxEventRepository outboxEventRepository,
            ProviderTokenVaultService tokenVaultService,
            AuditEventOutboxEmitter auditEmitter,
            ConsentPolicyProperties properties,
            Clock clock,
            JsonMapper jsonMapper) {
        this.consentRecordRepository = consentRecordRepository;
        this.consentHistoryRepository = consentHistoryRepository;
        this.externalConnectionRepository = externalConnectionRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.tokenVaultService = tokenVaultService;
        this.auditEmitter = auditEmitter;
        this.properties = properties;
        this.clock = clock;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(readOnly = true)
    public ConsentDtos.ConsentListResponse listConsents(
            CurrentUserContext user, ProviderCode providerCode, ConsentStatus status) {
        List<ConsentRecordEntity> records;
        if (providerCode != null && status != null) {
            records = consentRecordRepository.findByUserIdAndProviderCodeAndStatusOrderByGrantedAtDesc(
                    user.userId(), providerCode, status);
        } else if (providerCode != null) {
            records = consentRecordRepository.findByUserIdAndProviderCodeOrderByGrantedAtDesc(
                    user.userId(), providerCode);
        } else if (status != null) {
            records = consentRecordRepository.findByUserIdAndStatusOrderByGrantedAtDesc(user.userId(), status);
        } else {
            records = consentRecordRepository.findByUserIdOrderByGrantedAtDesc(user.userId());
        }
        return new ConsentDtos.ConsentListResponse(
                records.stream().map(ConsentGovernanceService::toDto).toList());
    }

    @Transactional
    public ConsentDtos.ConsentRecordDto grantConsent(
            CurrentUserContext user,
            ConsentDtos.GrantConsentRequest request,
            UUID idempotencyKey,
            UUID correlationId) {
        requireVerifiedEmail(user);
        if (idempotencyKey == null) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Idempotency-Key header (UUID) is required when granting consent.",
                    false);
        }

        List<String> validatedScopes = ReadOnlyScopePolicy.validateAndNormalize(request.requestedScopes());
        String consentVersion = request.consentVersion().trim();

        Optional<ConsentRecordEntity> existingByKey =
                consentRecordRepository.findByUserIdAndIdempotencyKey(user.userId(), idempotencyKey);
        if (existingByKey.isPresent()) {
            ConsentRecordEntity existing = existingByKey.get();
            boolean matches = existing.getProviderCode() == request.providerCode()
                    && existing.getPurpose() == request.purpose()
                    && existing.getConsentVersion().equals(consentVersion)
                    && Set.copyOf(existing.getGrantedScopes()).equals(Set.copyOf(validatedScopes));
            if (!matches) {
                throw new FinMindApiException(
                        HttpStatus.CONFLICT,
                        "IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency-Key was already used with a different consent payload.",
                        false);
            }
            return toDto(existing);
        }

        Optional<ConsentRecordEntity> existingActive =
                consentRecordRepository.findByUserIdAndProviderCodeAndPurposeAndStatus(
                        user.userId(), request.providerCode(), request.purpose(), ConsentStatus.ACTIVE);
        if (existingActive.isPresent()) {
            throw new FinMindApiException(
                    HttpStatus.CONFLICT,
                    "DUPLICATE_RESOURCE",
                    "An active consent already exists for this provider and purpose.",
                    false);
        }

        Instant now = clock.instant();
        UUID consentId = UuidCreator.getTimeOrderedEpoch();
        ConsentRecordEntity record = new ConsentRecordEntity(
                consentId,
                user.userId(),
                request.providerCode(),
                request.purpose(),
                consentVersion,
                validatedScopes,
                idempotencyKey,
                now,
                null);
        consentRecordRepository.save(record);

        ConsentHistoryEntity history = new ConsentHistoryEntity(
                UuidCreator.getTimeOrderedEpoch(),
                consentId,
                user.userId(),
                ConsentEventAction.GRANTED,
                consentVersion,
                validatedScopes,
                ConsentActorType.USER,
                correlationId,
                now);
        consentHistoryRepository.save(history);

        auditEmitter.enqueueAuditEvent(
                user.userId(),
                "USER",
                "CONSENT_CREATED",
                "CONSENT_RECORD",
                consentId.toString(),
                "SUCCESS",
                correlationId,
                Map.of(
                        "providerCode", request.providerCode().name(),
                        "purpose", request.purpose().name(),
                        "consentVersion", consentVersion));

        log.info(
                "Recorded explicit read-only consent (consentId={}, provider={}, purpose={})",
                consentId,
                request.providerCode(),
                request.purpose());
        return toDto(record);
    }

    @Transactional(readOnly = true)
    public ConsentDtos.ConsentHistoryPageResponse listConsentHistory(
            CurrentUserContext user, ProviderCode providerCode, int limit, String cursor) {
        if (limit < 1 || limit > 100) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "limit must be between 1 and 100.", false);
        }

        List<UUID> filteredConsentIds = null;
        if (providerCode != null) {
            filteredConsentIds = consentRecordRepository
                    .findByUserIdAndProviderCodeOrderByGrantedAtDesc(user.userId(), providerCode)
                    .stream()
                    .map(ConsentRecordEntity::getId)
                    .toList();
            if (filteredConsentIds.isEmpty()) {
                return new ConsentDtos.ConsentHistoryPageResponse(
                        List.of(), new ConsentDtos.CursorPageMeta(null, false, limit));
            }
        }

        PageRequest pageRequest = PageRequest.of(0, limit + 1);
        List<ConsentHistoryEntity> fetched;
        if (cursor == null || cursor.isBlank()) {
            fetched = consentHistoryRepository.findUserHistoryFirstPage(user.userId(), filteredConsentIds, pageRequest);
        } else {
            HistoryCursor decoded = decodeCursor(cursor);
            fetched = consentHistoryRepository.findUserHistoryAfterCursor(
                    user.userId(), filteredConsentIds, decoded.createdAt(), decoded.id(), pageRequest);
        }

        boolean hasMore = fetched.size() > limit;
        List<ConsentHistoryEntity> pageItems = hasMore ? fetched.subList(0, limit) : fetched;
        String nextCursor = hasMore
                ? encodeCursor(
                        pageItems.get(pageItems.size() - 1).getCreatedAt(),
                        pageItems.get(pageItems.size() - 1).getId())
                : null;

        List<ConsentDtos.ConsentHistoryEntryDto> dtos = pageItems.stream()
                .map(h -> new ConsentDtos.ConsentHistoryEntryDto(
                        h.getId(),
                        h.getConsentRecordId(),
                        h.getEventAction(),
                        h.getConsentVersion(),
                        h.getScopesSnapshot(),
                        h.getActorType(),
                        h.getCorrelationId(),
                        h.getCreatedAt()))
                .toList();
        return new ConsentDtos.ConsentHistoryPageResponse(dtos, new ConsentDtos.CursorPageMeta(nextCursor, hasMore, limit));
    }

    @Transactional
    public ConsentDtos.RevocationResponse revokeConsent(
            CurrentUserContext user, UUID consentId, UUID correlationId) {
        ConsentRecordEntity record = consentRecordRepository
                .findByIdAndUserId(consentId, user.userId())
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Consent record not found.", false));

        if (record.getStatus() == ConsentStatus.REVOKED) {
            return new ConsentDtos.RevocationResponse(
                    record.getId(),
                    record.getProviderCode(),
                    ConsentStatus.REVOKED.name(),
                    record.getRevokedAt(),
                    record.getRevokedAt(),
                    true,
                    ProviderRevokeStatus.NOT_APPLICABLE,
                    CLEANUP_POLICY_REF_OQ_38);
        }

        Instant now = clock.instant();
        record.revoke(now);
        consentRecordRepository.save(record);

        consentHistoryRepository.save(new ConsentHistoryEntity(
                UuidCreator.getTimeOrderedEpoch(),
                record.getId(),
                user.userId(),
                ConsentEventAction.REVOKED_BY_USER,
                record.getConsentVersion(),
                record.getGrantedScopes(),
                ConsentActorType.USER,
                correlationId,
                now));

        List<ExternalConnectionEntity> linkedConnections =
                externalConnectionRepository.findByUserIdAndConsentRecordIdAndStatusIn(
                        user.userId(), record.getId(), ACTIVE_CONNECTION_STATUSES);
        UUID revokedConnectionId = null;
        for (ExternalConnectionEntity connection : linkedConnections) {
            tokenVaultService.destroyTokensForConnection(
                    user.userId(), connection.getId(), record.getProviderCode(), correlationId);
            connection.revoke(ProviderRevokeStatus.NOT_APPLICABLE, now);
            externalConnectionRepository.save(connection);
            revokedConnectionId = connection.getId();
        }

        enqueueConsentRevokedOutbox(
                user.userId(),
                record.getId(),
                revokedConnectionId,
                record.getProviderCode(),
                "CONSENT_REVOKED",
                correlationId,
                now);

        auditEmitter.enqueueAuditEvent(
                user.userId(),
                "USER",
                "CONSENT_REVOKED",
                "CONSENT_RECORD",
                record.getId().toString(),
                "SUCCESS",
                correlationId,
                Map.of("providerCode", record.getProviderCode().name(), "tokenPurged", true));

        log.info("Revoked consent record (consentId={}, provider={})", record.getId(), record.getProviderCode());
        return new ConsentDtos.RevocationResponse(
                record.getId(),
                record.getProviderCode(),
                ConsentStatus.REVOKED.name(),
                now,
                now,
                true,
                ProviderRevokeStatus.NOT_APPLICABLE,
                CLEANUP_POLICY_REF_OQ_38);
    }

    @Transactional(readOnly = true)
    public ConsentDtos.ExternalConnectionListResponse listConnections(CurrentUserContext user) {
        List<ConsentDtos.ExternalConnectionSummaryDto> summaries = java.util.Arrays.stream(ProviderCode.values())
                .map(provider -> buildConnectionSummary(user.userId(), provider))
                .toList();
        return new ConsentDtos.ExternalConnectionListResponse(summaries);
    }

    @Transactional(readOnly = true)
    public ConsentDtos.ExternalConnectionSummaryDto getConnectionStatus(
            CurrentUserContext user, ProviderCode providerCode) {
        return buildConnectionSummary(user.userId(), providerCode);
    }

    @Transactional(readOnly = true)
    public void assertProviderGateOpenForConnection(CurrentUserContext user, ProviderCode providerCode) {
        requireVerifiedEmail(user);
        if (!isProviderEnabled(providerCode)) {
            throw new FinMindApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "PROVIDER_NOT_APPROVED_GATED",
                    "External provider " + providerCode.name()
                            + " is currently disabled pending commercial and OAuth approval (DEC-14 / OQ-06).",
                    false);
        }
    }

    @Transactional
    public ConsentDtos.RevocationResponse disconnectProvider(
            CurrentUserContext user, ProviderCode providerCode, UUID correlationId) {
        Optional<ExternalConnectionEntity> activeConnection =
                externalConnectionRepository.findByUserIdAndProviderCodeAndStatusIn(
                        user.userId(), providerCode, ACTIVE_CONNECTION_STATUSES);
        Optional<ConsentRecordEntity> activeConsent =
                consentRecordRepository.findByUserIdAndProviderCodeAndPurposeAndStatus(
                        user.userId(), providerCode, com.finmind.consent.domain.ConsentPurpose.PORTFOLIO_READ_ONLY, ConsentStatus.ACTIVE);

        if (activeConnection.isEmpty() && activeConsent.isEmpty()) {
            throw new FinMindApiException(
                    HttpStatus.NOT_FOUND,
                    "RESOURCE_NOT_FOUND",
                    "No active provider connection or consent found for " + providerCode.name() + ".",
                    false);
        }

        Instant now = clock.instant();
        UUID consentId = null;
        if (activeConsent.isPresent()) {
            ConsentRecordEntity consent = activeConsent.get();
            consent.revoke(now);
            consentRecordRepository.save(consent);
            consentId = consent.getId();
            consentHistoryRepository.save(new ConsentHistoryEntity(
                    UuidCreator.getTimeOrderedEpoch(),
                    consent.getId(),
                    user.userId(),
                    ConsentEventAction.REVOKED_BY_USER,
                    consent.getConsentVersion(),
                    consent.getGrantedScopes(),
                    ConsentActorType.USER,
                    correlationId,
                    now));
        }

        UUID connectionId = null;
        if (activeConnection.isPresent()) {
            ExternalConnectionEntity connection = activeConnection.get();
            tokenVaultService.destroyTokensForConnection(user.userId(), connection.getId(), providerCode, correlationId);
            connection.revoke(ProviderRevokeStatus.NOT_APPLICABLE, now);
            externalConnectionRepository.save(connection);
            connectionId = connection.getId();
            if (consentId == null) {
                consentId = connection.getConsentRecordId();
            }
        }

        enqueueConsentRevokedOutbox(
                user.userId(), consentId, connectionId, providerCode, "USER_DISCONNECT", correlationId, now);

        auditEmitter.enqueueAuditEvent(
                user.userId(),
                "USER",
                "PROVIDER_DISCONNECTED",
                "EXTERNAL_CONNECTION",
                connectionId != null ? connectionId.toString() : String.valueOf(consentId),
                "SUCCESS",
                correlationId,
                Map.of("providerCode", providerCode.name(), "tokenPurged", true));

        return new ConsentDtos.RevocationResponse(
                consentId,
                providerCode,
                ConsentStatus.REVOKED.name(),
                now,
                now,
                true,
                ProviderRevokeStatus.NOT_APPLICABLE,
                CLEANUP_POLICY_REF_OQ_38);
    }

    private ConsentDtos.ExternalConnectionSummaryDto buildConnectionSummary(UUID userId, ProviderCode providerCode) {
        String gateStatus = isProviderEnabled(providerCode) ? "ENABLED" : "GATED_PENDING_APPROVAL";
        Optional<ExternalConnectionEntity> latestConnection =
                externalConnectionRepository.findTopByUserIdAndProviderCodeOrderByCreatedAtDesc(userId, providerCode);
        Optional<ConsentRecordEntity> activeConsent =
                consentRecordRepository.findByUserIdAndProviderCodeAndPurposeAndStatus(
                        userId, providerCode, com.finmind.consent.domain.ConsentPurpose.PORTFOLIO_READ_ONLY, ConsentStatus.ACTIVE);

        if (latestConnection.isEmpty()) {
            return new ConsentDtos.ExternalConnectionSummaryDto(
                    null,
                    providerCode,
                    gateStatus,
                    "DISCONNECTED",
                    activeConsent.map(ConsentRecordEntity::getId).orElse(null),
                    activeConsent.map(ConsentRecordEntity::getGrantedScopes).orElse(List.of()),
                    null,
                    null,
                    null,
                    null);
        }

        ExternalConnectionEntity conn = latestConnection.get();
        List<String> scopes = activeConsent.map(ConsentRecordEntity::getGrantedScopes).orElse(List.of());
        return new ConsentDtos.ExternalConnectionSummaryDto(
                conn.getId(),
                providerCode,
                gateStatus,
                conn.getStatus().name(),
                conn.getConsentRecordId(),
                scopes,
                conn.getConnectedAt(),
                conn.getLastTokenRefreshAt(),
                conn.getDisconnectedAt(),
                conn.getLastErrorCode());
    }

    private void enqueueConsentRevokedOutbox(
            UUID userId,
            UUID consentRecordId,
            UUID externalConnectionId,
            ProviderCode providerCode,
            String revocationReason,
            UUID correlationId,
            Instant occurredAt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("consentRecordId", consentRecordId);
        payload.put("externalConnectionId", externalConnectionId);
        payload.put("providerCode", providerCode.name());
        payload.put("revocationReason", revocationReason);
        payload.put("cleanupAction", CLEANUP_POLICY_PENDING_OQ_38);
        payload.put("revokedAt", occurredAt);

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                UuidCreator.getTimeOrderedEpoch(),
                EVENT_CONSENT_REVOKED_V1,
                EventEnvelope.SCHEMA_VERSION_V1,
                occurredAt,
                "consent-service",
                "ConsentRecord",
                consentRecordId,
                userId,
                correlationId,
                null,
                null,
                payload);

        OutboxEventEntity outbox = new OutboxEventEntity(
                envelope.eventId(),
                "ConsentRecord",
                consentRecordId,
                EVENT_CONSENT_REVOKED_V1,
                EVENT_CONSENT_REVOKED_V1,
                EventEnvelope.SCHEMA_VERSION_V1,
                correlationId,
                userId,
                jsonMapper.writeValueAsString(envelope),
                occurredAt);
        outboxEventRepository.save(outbox);
    }

    private boolean isProviderEnabled(ProviderCode providerCode) {
        return switch (providerCode) {
            case INDMONEY_MCP -> properties.getGates().isIndmoneyEnabled();
        };
    }

    private static void requireVerifiedEmail(CurrentUserContext user) {
        if (!user.emailVerified()) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "EMAIL_NOT_VERIFIED",
                    "A verified email address is required before granting external provider consent.",
                    false);
        }
    }

    private static ConsentDtos.ConsentRecordDto toDto(ConsentRecordEntity e) {
        return new ConsentDtos.ConsentRecordDto(
                e.getId(),
                e.getProviderCode(),
                e.getPurpose(),
                e.getConsentVersion(),
                e.getGrantedScopes(),
                e.getStatus(),
                e.getGrantedAt(),
                e.getExpiresAt(),
                e.getRevokedAt(),
                e.getVersion());
    }

    private record HistoryCursor(Instant createdAt, UUID id) {}

    private static String encodeCursor(Instant createdAt, UUID id) {
        String raw = createdAt.toString() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static HistoryCursor decodeCursor(String cursor) {
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Malformed cursor");
            }
            return new HistoryCursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
        } catch (RuntimeException ex) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid pagination cursor.", false);
        }
    }
}
