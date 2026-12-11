package com.finmind.consent.application;

import com.finmind.consent.crypto.EnvelopeCipher;
import com.finmind.consent.crypto.EnvelopeCryptoException;
import com.finmind.consent.crypto.KmsKeyProvider;
import com.finmind.consent.domain.EncryptedTokenSecretEntity;
import com.finmind.consent.domain.ProviderCode;
import com.finmind.consent.messaging.AuditEventOutboxEmitter;
import com.finmind.consent.repository.EncryptedTokenSecretRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Isolated KMS envelope-encrypted OAuth token vault confined strictly to consent-service (ADR-008 / A-SEC-09).
 * Never persists or logs plaintext provider tokens, DEKs, or KEKs.
 */
@Service
public class ProviderTokenVaultService {

    private static final Logger log = LoggerFactory.getLogger(ProviderTokenVaultService.class);

    private final EncryptedTokenSecretRepository tokenRepository;
    private final EnvelopeCipher envelopeCipher;
    private final KmsKeyProvider kmsKeyProvider;
    private final AuditEventOutboxEmitter auditEmitter;
    private final Clock clock;

    public ProviderTokenVaultService(
            EncryptedTokenSecretRepository tokenRepository,
            EnvelopeCipher envelopeCipher,
            KmsKeyProvider kmsKeyProvider,
            AuditEventOutboxEmitter auditEmitter,
            Clock clock) {
        this.tokenRepository = tokenRepository;
        this.envelopeCipher = envelopeCipher;
        this.kmsKeyProvider = kmsKeyProvider;
        this.auditEmitter = auditEmitter;
        this.clock = clock;
    }

    @Transactional
    public EncryptedTokenSecretEntity storeOrRotateTokens(
            UUID userId,
            UUID connectionId,
            ProviderCode providerCode,
            String plaintextAccessToken,
            String plaintextRefreshToken,
            Instant accessExpiresAt,
            Instant refreshExpiresAt,
            UUID correlationId) {
        Instant now = clock.instant();
        Map<String, String> kmsContext = kmsContext(userId, connectionId, providerCode);
        String accessAad = aad(userId, connectionId, providerCode, "access");
        String refreshAad = aad(userId, connectionId, providerCode, "refresh");

        EnvelopeCipher.EncryptedTokenPair encrypted = envelopeCipher.encryptTokenPair(
                plaintextAccessToken, accessAad, plaintextRefreshToken, refreshAad, kmsContext, kmsKeyProvider);

        Optional<EncryptedTokenSecretEntity> existing =
                tokenRepository.findByConnectionIdAndUserId(connectionId, userId);

        EncryptedTokenSecretEntity saved;
        String auditAction;
        if (existing.isPresent()) {
            EncryptedTokenSecretEntity entity = existing.get();
            entity.rotateTokens(
                    encrypted.kmsKeyId(),
                    encrypted.encryptedDek(),
                    encrypted.accessCiphertext(),
                    encrypted.accessNonce(),
                    encrypted.refreshCiphertext(),
                    encrypted.refreshNonce(),
                    accessExpiresAt,
                    refreshExpiresAt,
                    now);
            saved = tokenRepository.save(entity);
            auditAction = "PROVIDER_TOKEN_ROTATED";
        } else {
            EncryptedTokenSecretEntity entity = new EncryptedTokenSecretEntity(
                    connectionId,
                    userId,
                    encrypted.kmsKeyId(),
                    encrypted.encryptedDek(),
                    encrypted.accessCiphertext(),
                    encrypted.accessNonce(),
                    encrypted.refreshCiphertext(),
                    encrypted.refreshNonce(),
                    accessExpiresAt,
                    refreshExpiresAt,
                    now);
            saved = tokenRepository.save(entity);
            auditAction = "PROVIDER_TOKEN_ENCRYPTED";
        }

        auditEmitter.enqueueAuditEvent(
                userId,
                "SYSTEM",
                auditAction,
                "ENCRYPTED_TOKEN_SECRET",
                connectionId.toString(),
                "SUCCESS",
                correlationId,
                Map.of(
                        "providerCode", providerCode.name(),
                        "kmsKeyId", saved.getKmsKeyId(),
                        "rotationCount", saved.getRotationCount(),
                        "hasRefreshToken", saved.getRefreshTokenCiphertext() != null));
        log.info(
                "Persisted KMS envelope-encrypted provider token (connectionId={}, provider={}, action={}, rotationCount={})",
                connectionId,
                providerCode,
                auditAction,
                saved.getRotationCount());
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<DecryptedAccessToken> decryptAccessToken(
            UUID userId, UUID connectionId, ProviderCode providerCode, UUID correlationId) {
        Optional<EncryptedTokenSecretEntity> found =
                tokenRepository.findByConnectionIdAndUserId(connectionId, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        EncryptedTokenSecretEntity entity = found.get();
        try {
            String plaintextAccess = envelopeCipher.decrypt(
                    new EnvelopeCipher.EncryptedPayload(
                            entity.getKmsKeyId(),
                            EnvelopeCipher.ALGORITHM,
                            entity.getEncryptedDek(),
                            entity.getAccessTokenIv(),
                            entity.getAccessTokenCiphertext()),
                    aad(userId, connectionId, providerCode, "access"),
                    kmsContext(userId, connectionId, providerCode),
                    kmsKeyProvider);
            return Optional.of(new DecryptedAccessToken(plaintextAccess, entity.getAccessTokenExpiresAt()));
        } catch (EnvelopeCryptoException ex) {
            log.warn(
                    "KMS vault access-token decryption failed (connectionId={}, provider={})",
                    connectionId,
                    providerCode);
            throw ex;
        }
    }

    @Transactional
    public boolean destroyTokensForConnection(UUID userId, UUID connectionId, ProviderCode providerCode, UUID correlationId) {
        long deleted = tokenRepository.deleteByConnectionIdAndUserId(connectionId, userId);
        if (deleted > 0) {
            auditEmitter.enqueueAuditEvent(
                    userId,
                    "SYSTEM",
                    "PROVIDER_TOKEN_PURGED",
                    "ENCRYPTED_TOKEN_SECRET",
                    connectionId.toString(),
                    "SUCCESS",
                    correlationId,
                    Map.of("providerCode", providerCode.name(), "purgedCount", deleted));
        }
        return deleted > 0;
    }

    @Transactional
    public long destroyAllTokensForUser(UUID userId) {
        return tokenRepository.deleteByUserId(userId);
    }

    private static Map<String, String> kmsContext(UUID userId, UUID connectionId, ProviderCode providerCode) {
        return Map.of(
                "service", "consent-service",
                "userId", userId.toString(),
                "connectionId", connectionId.toString(),
                "providerCode", providerCode.name());
    }

    private static String aad(UUID userId, UUID connectionId, ProviderCode providerCode, String kind) {
        return userId + "|" + connectionId + "|" + providerCode.name() + "|" + kind;
    }

    public record DecryptedAccessToken(String accessToken, Instant expiresAt) {}
}
