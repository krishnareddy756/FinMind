package com.finmind.consent.application;

import com.finmind.common.messaging.EventEnvelope;
import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.web.FinMindApiException;
import com.finmind.consent.api.ConsentDtos;
import com.finmind.consent.config.ConsentPolicyProperties;
import com.finmind.consent.crypto.EnvelopeCipher;
import com.finmind.consent.crypto.KmsKeyProvider;
import com.finmind.consent.domain.ConnectionStatus;
import com.finmind.consent.domain.ConsentRecordEntity;
import com.finmind.consent.domain.ConsentStatus;
import com.finmind.consent.domain.ExternalConnectionEntity;
import com.finmind.consent.domain.OAuthAuthStateEntity;
import com.finmind.consent.domain.OutboxEventEntity;
import com.finmind.consent.domain.ProviderCode;
import com.finmind.consent.domain.ReadOnlyScopePolicy;
import com.finmind.consent.messaging.AuditEventOutboxEmitter;
import com.finmind.consent.oauth.OAuthProviderAdapter;
import com.finmind.consent.oauth.PkceS256Codec;
import com.finmind.consent.repository.ConsentRecordRepository;
import com.finmind.consent.repository.ExternalConnectionRepository;
import com.finmind.consent.repository.OAuthAuthStateRepository;
import com.finmind.consent.repository.OutboxEventRepository;
import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * OAuth 2.1 Authorization Code + PKCE (S256) lifecycle service backed by PostgreSQL oauth_auth_states
 * (PF-04 / DMD-016 / ADR-008). Keeps consent-service 100% Redis-free and enforces DEC-14 provider gates.
 */
@Service
public class OAuthAuthorizationService {

    public static final String EVENT_CONSENT_GRANTED_V1 = "consent.granted.v1";
    private static final Set<ConnectionStatus> ACTIVE_CONNECTION_STATUSES =
            EnumSet.of(ConnectionStatus.PENDING_AUTH, ConnectionStatus.CONNECTED, ConnectionStatus.REFRESH_REQUIRED);

    private static final Logger log = LoggerFactory.getLogger(OAuthAuthorizationService.class);

    private final ConsentRecordRepository consentRecordRepository;
    private final ExternalConnectionRepository connectionRepository;
    private final OAuthAuthStateRepository oauthStateRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ProviderTokenVaultService tokenVaultService;
    private final OAuthProviderAdapter oauthProviderAdapter;
    private final PkceS256Codec pkceCodec;
    private final EnvelopeCipher envelopeCipher;
    private final KmsKeyProvider kmsKeyProvider;
    private final AuditEventOutboxEmitter auditEmitter;
    private final ConsentPolicyProperties properties;
    private final Clock clock;
    private final JsonMapper jsonMapper;

    public OAuthAuthorizationService(
            ConsentRecordRepository consentRecordRepository,
            ExternalConnectionRepository connectionRepository,
            OAuthAuthStateRepository oauthStateRepository,
            OutboxEventRepository outboxEventRepository,
            ProviderTokenVaultService tokenVaultService,
            OAuthProviderAdapter oauthProviderAdapter,
            PkceS256Codec pkceCodec,
            EnvelopeCipher envelopeCipher,
            KmsKeyProvider kmsKeyProvider,
            AuditEventOutboxEmitter auditEmitter,
            ConsentPolicyProperties properties,
            Clock clock,
            JsonMapper jsonMapper) {
        this.consentRecordRepository = consentRecordRepository;
        this.connectionRepository = connectionRepository;
        this.oauthStateRepository = oauthStateRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.tokenVaultService = tokenVaultService;
        this.oauthProviderAdapter = oauthProviderAdapter;
        this.pkceCodec = pkceCodec;
        this.envelopeCipher = envelopeCipher;
        this.kmsKeyProvider = kmsKeyProvider;
        this.auditEmitter = auditEmitter;
        this.properties = properties;
        this.clock = clock;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public ConsentDtos.InitiateConnectionResponse initiate(
            CurrentUserContext user,
            ProviderCode providerCode,
            ConsentDtos.InitiateConnectionRequest request,
            UUID correlationId) {
        if (!user.emailVerified()) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "EMAIL_NOT_VERIFIED",
                    "A verified email address is required before connecting an external financial provider.",
                    false);
        }
        assertProviderEnabled(providerCode);

        ConsentRecordEntity consent = consentRecordRepository
                .findByIdAndUserId(request.consentRecordId(), user.userId())
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.FORBIDDEN,
                        "CONSENT_REQUIRED",
                        "An active read-only consent record owned by the authenticated user is required.",
                        false));
        Instant now = clock.instant();
        if (consent.getProviderCode() != providerCode || !consent.isEffectiveActive(now)) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "CONSENT_REQUIRED",
                    "Consent record is not active for provider " + providerCode.name() + ".",
                    false);
        }

        List<String> validatedScopes = ReadOnlyScopePolicy.validateAndNormalize(consent.getGrantedScopes());
        String redirectUri = resolveAndValidateRedirectUri(request.redirectUri());

        Optional<ExternalConnectionEntity> existingActive =
                connectionRepository.findByUserIdAndProviderCodeAndStatusIn(
                        user.userId(), providerCode, ACTIVE_CONNECTION_STATUSES);
        if (existingActive.isPresent() && existingActive.get().getStatus() == ConnectionStatus.CONNECTED) {
            throw new FinMindApiException(
                    HttpStatus.CONFLICT,
                    "DUPLICATE_RESOURCE",
                    "An active connection already exists for " + providerCode.name() + ".",
                    false);
        }

        ExternalConnectionEntity connection = existingActive.orElseGet(() -> connectionRepository.save(
                new ExternalConnectionEntity(
                        UuidCreator.getTimeOrderedEpoch(), user.userId(), consent.getId(), providerCode, now)));

        String rawState = pkceCodec.generateOpaqueState();
        String stateHash = pkceCodec.sha256Hex(rawState);
        String codeVerifier = pkceCodec.generateCodeVerifier();
        String codeChallenge = pkceCodec.deriveCodeChallengeS256(codeVerifier);
        Instant expiresAt = now.plus(properties.getConsent().getOauthStateTtl());

        EnvelopeCipher.EncryptedPayload encryptedVerifier = envelopeCipher.encrypt(
                codeVerifier,
                pkceAad(user.userId(), stateHash, providerCode),
                pkceKmsContext(user.userId(), consent.getId(), providerCode),
                kmsKeyProvider);

        oauthStateRepository.save(new OAuthAuthStateEntity(
                stateHash,
                user.userId(),
                consent.getId(),
                providerCode,
                encryptedVerifier.kmsKeyId(),
                encryptedVerifier.encryptedDek(),
                encryptedVerifier.ciphertext(),
                encryptedVerifier.nonce(),
                redirectUri,
                request.returnPath(),
                expiresAt,
                now));

        String authorizationUrl = oauthProviderAdapter.buildAuthorizationUrl(
                providerCode, redirectUri, rawState, codeChallenge, validatedScopes);

        auditEmitter.enqueueAuditEvent(
                user.userId(),
                "USER",
                "OAUTH_AUTHORIZATION_INITIATED",
                "EXTERNAL_CONNECTION",
                connection.getId().toString(),
                "SUCCESS",
                correlationId,
                Map.of("providerCode", providerCode.name(), "consentRecordId", consent.getId().toString()));
        log.info(
                "Initiated OAuth 2.1 PKCE handshake (connectionId={}, provider={})",
                connection.getId(),
                providerCode);

        return new ConsentDtos.InitiateConnectionResponse(
                connection.getId(), providerCode, authorizationUrl, rawState, validatedScopes, expiresAt);
    }

    @Transactional
    public ConsentDtos.ExternalConnectionSummaryDto completeCallback(
            CurrentUserContext user,
            ProviderCode providerCode,
            ConsentDtos.CompleteConnectionRequest request,
            UUID correlationId) {
        if (!user.emailVerified()) {
            throw new FinMindApiException(
                    HttpStatus.FORBIDDEN,
                    "EMAIL_NOT_VERIFIED",
                    "A verified email address is required.",
                    false);
        }
        assertProviderEnabled(providerCode);

        Instant now = clock.instant();
        String stateHash = pkceCodec.sha256Hex(request.state());
        Optional<OAuthAuthStateEntity> stateOpt =
                oauthStateRepository.findByStateHashAndUserId(stateHash, user.userId());

        if (stateOpt.isEmpty()) {
            auditEmitter.enqueueAuditEvent(
                    user.userId(),
                    "USER",
                    "OAUTH_AUTHORIZATION_REJECTED",
                    "OAUTH_AUTH_STATE",
                    null,
                    "DENIED",
                    correlationId,
                    Map.of("providerCode", providerCode.name(), "reason", "STATE_NOT_FOUND_OR_USER_MISMATCH"));
            throw new FinMindApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "TOKEN_EXPIRED_OR_CONSUMED",
                    "OAuth state is invalid, expired, already consumed, or bound to another user session.",
                    false);
        }

        OAuthAuthStateEntity authState = stateOpt.get();
        if (authState.getProviderCode() != providerCode || authState.isConsumed() || authState.isExpired(now)) {
            auditEmitter.enqueueAuditEvent(
                    user.userId(),
                    "USER",
                    "OAUTH_AUTHORIZATION_REJECTED",
                    "OAUTH_AUTH_STATE",
                    authState.getConsentRecordId().toString(),
                    "DENIED",
                    correlationId,
                    Map.of(
                            "providerCode", providerCode.name(),
                            "reason", authState.isConsumed() ? "STATE_REPLAY" : "STATE_EXPIRED_OR_PROVIDER_MISMATCH"));
            throw new FinMindApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "TOKEN_EXPIRED_OR_CONSUMED",
                    "OAuth state has expired or has already been consumed.",
                    false);
        }

        // Single-use state consumption before external code exchange (prevents replay race)
        authState.markConsumed(now);
        oauthStateRepository.saveAndFlush(authState);

        ConsentRecordEntity consent = consentRecordRepository
                .findByIdAndUserId(authState.getConsentRecordId(), user.userId())
                .filter(c -> c.getStatus() == ConsentStatus.ACTIVE && c.isEffectiveActive(now))
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.FORBIDDEN,
                        "CONSENT_REQUIRED",
                        "Linked consent record is no longer active.",
                        false));

        String decryptedVerifier = envelopeCipher.decrypt(
                new EnvelopeCipher.EncryptedPayload(
                        authState.getKmsKeyId(),
                        EnvelopeCipher.ALGORITHM,
                        authState.getEncryptedDek(),
                        authState.getCodeVerifierIv(),
                        authState.getEncryptedCodeVerifier()),
                pkceAad(user.userId(), stateHash, providerCode),
                pkceKmsContext(user.userId(), authState.getConsentRecordId(), providerCode),
                kmsKeyProvider);

        OAuthProviderAdapter.TokenExchangeResult exchange = oauthProviderAdapter.exchangeAuthorizationCode(
                providerCode, request.code(), decryptedVerifier, authState.getRedirectUri());

        // Enforce strict read-only scope check on provider-returned scopes (rejects insights:write even if provider returns it)
        List<String> grantedScopes = ReadOnlyScopePolicy.validateAndNormalize(exchange.grantedScopes());

        ExternalConnectionEntity connection = connectionRepository
                .findByUserIdAndProviderCodeAndStatusIn(user.userId(), providerCode, ACTIVE_CONNECTION_STATUSES)
                .orElseGet(() -> new ExternalConnectionEntity(
                        UuidCreator.getTimeOrderedEpoch(), user.userId(), consent.getId(), providerCode, now));
        connection.markConnected(exchange.providerAccountRef(), now);
        connectionRepository.save(connection);

        tokenVaultService.storeOrRotateTokens(
                user.userId(),
                connection.getId(),
                providerCode,
                exchange.accessToken(),
                exchange.refreshToken(),
                exchange.accessTokenExpiresAt(),
                exchange.refreshTokenExpiresAt(),
                correlationId);

        enqueueConsentGrantedOutbox(
                user.userId(), consent, connection, grantedScopes, correlationId, now);

        auditEmitter.enqueueAuditEvent(
                user.userId(),
                "USER",
                "OAUTH_AUTHORIZATION_COMPLETED",
                "EXTERNAL_CONNECTION",
                connection.getId().toString(),
                "SUCCESS",
                correlationId,
                Map.of("providerCode", providerCode.name(), "consentRecordId", consent.getId().toString()));
        auditEmitter.enqueueAuditEvent(
                user.userId(),
                "USER",
                "PROVIDER_CONNECTED",
                "EXTERNAL_CONNECTION",
                connection.getId().toString(),
                "SUCCESS",
                correlationId,
                Map.of("providerCode", providerCode.name(), "grantedScopesCount", grantedScopes.size()));

        return new ConsentDtos.ExternalConnectionSummaryDto(
                connection.getId(),
                providerCode,
                "ENABLED",
                connection.getStatus().name(),
                consent.getId(),
                grantedScopes,
                connection.getConnectedAt(),
                connection.getLastTokenRefreshAt(),
                connection.getDisconnectedAt(),
                connection.getLastErrorCode());
    }

    private void enqueueConsentGrantedOutbox(
            UUID userId,
            ConsentRecordEntity consent,
            ExternalConnectionEntity connection,
            List<String> grantedScopes,
            UUID correlationId,
            Instant now) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("consentRecordId", consent.getId());
        payload.put("externalConnectionId", connection.getId());
        payload.put("providerCode", connection.getProviderCode().name());
        payload.put("purpose", consent.getPurpose().name());
        payload.put("consentVersion", consent.getConsentVersion());
        payload.put("grantedScopes", grantedScopes);
        payload.put("connectedAt", now);

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                UuidCreator.getTimeOrderedEpoch(),
                EVENT_CONSENT_GRANTED_V1,
                EventEnvelope.SCHEMA_VERSION_V1,
                now,
                "consent-service",
                "ExternalConnection",
                connection.getId(),
                userId,
                correlationId,
                null,
                null,
                payload);
        outboxEventRepository.save(new OutboxEventEntity(
                envelope.eventId(),
                "ExternalConnection",
                connection.getId(),
                EVENT_CONSENT_GRANTED_V1,
                EVENT_CONSENT_GRANTED_V1,
                EventEnvelope.SCHEMA_VERSION_V1,
                correlationId,
                userId,
                jsonMapper.writeValueAsString(envelope),
                now));
    }

    private String resolveAndValidateRedirectUri(String requestedRedirectUri) {
        List<String> allowlist = properties.getConsent().getAllowedRedirectUris();
        String target = (requestedRedirectUri != null && !requestedRedirectUri.isBlank())
                ? requestedRedirectUri
                : (allowlist != null && !allowlist.isEmpty() ? allowlist.get(0) : null);
        return pkceCodec.validateRedirectUri(target, allowlist);
    }

    private void assertProviderEnabled(ProviderCode providerCode) {
        boolean enabled = switch (providerCode) {
            case INDMONEY_MCP -> properties.getGates().isIndmoneyEnabled();
        };
        if (!enabled) {
            throw new FinMindApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "PROVIDER_NOT_APPROVED_GATED",
                    "External provider " + providerCode.name()
                            + " is currently disabled pending commercial and OAuth approval (DEC-14 / OQ-06).",
                    false);
        }
    }

    private static Map<String, String> pkceKmsContext(UUID userId, UUID consentId, ProviderCode providerCode) {
        return Map.of(
                "service", "consent-service",
                "kind", "oauth-pkce",
                "userId", userId.toString(),
                "consentRecordId", consentId.toString(),
                "providerCode", providerCode.name());
    }

    private static String pkceAad(UUID userId, String stateHash, ProviderCode providerCode) {
        return userId + "|" + stateHash + "|" + providerCode.name() + "|pkce";
    }
}
