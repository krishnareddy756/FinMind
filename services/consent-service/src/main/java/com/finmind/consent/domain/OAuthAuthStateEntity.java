package com.finmind.consent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

/**
 * Ephemeral single-use OAuth 2.1 PKCE state record persisted in PostgreSQL (PF-04 / DMD-016).
 * Stores ONLY SHA-256 hashed state and KMS envelope-encrypted PKCE code_verifier.
 */
@Entity
@Table(name = "oauth_auth_states")
public class OAuthAuthStateEntity {

    @Id
    @Column(name = "state_hash", nullable = false, updatable = false, length = 64, columnDefinition = "bpchar(64)")
    private String stateHash;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "consent_record_id", nullable = false, updatable = false)
    private UUID consentRecordId;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_code", nullable = false, updatable = false, length = 48)
    private ProviderCode providerCode;

    @Column(name = "kms_key_id", nullable = false, updatable = false, length = 256)
    private String kmsKeyId;

    @Column(name = "encrypted_dek", nullable = false, updatable = false)
    private byte[] encryptedDek;

    @Column(name = "encrypted_code_verifier", nullable = false, updatable = false)
    private byte[] encryptedCodeVerifier;

    @Column(name = "code_verifier_iv", nullable = false, updatable = false)
    private byte[] codeVerifierIv;

    @Column(name = "redirect_uri", nullable = false, updatable = false, length = 512)
    private String redirectUri;

    @Column(name = "return_path", updatable = false, length = 128)
    private String returnPath;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OAuthAuthStateEntity() {}

    public OAuthAuthStateEntity(
            String stateHash,
            UUID userId,
            UUID consentRecordId,
            ProviderCode providerCode,
            String kmsKeyId,
            byte[] encryptedDek,
            byte[] encryptedCodeVerifier,
            byte[] codeVerifierIv,
            String redirectUri,
            String returnPath,
            Instant expiresAt,
            Instant createdAt) {
        this.stateHash = stateHash;
        this.userId = userId;
        this.consentRecordId = consentRecordId;
        this.providerCode = providerCode;
        this.kmsKeyId = kmsKeyId;
        this.encryptedDek = Arrays.copyOf(encryptedDek, encryptedDek.length);
        this.encryptedCodeVerifier = Arrays.copyOf(encryptedCodeVerifier, encryptedCodeVerifier.length);
        this.codeVerifierIv = Arrays.copyOf(codeVerifierIv, codeVerifierIv.length);
        this.redirectUri = redirectUri;
        this.returnPath = returnPath;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public String getStateHash() {
        return stateHash;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getConsentRecordId() {
        return consentRecordId;
    }

    public ProviderCode getProviderCode() {
        return providerCode;
    }

    public String getKmsKeyId() {
        return kmsKeyId;
    }

    public byte[] getEncryptedDek() {
        return Arrays.copyOf(encryptedDek, encryptedDek.length);
    }

    public byte[] getEncryptedCodeVerifier() {
        return Arrays.copyOf(encryptedCodeVerifier, encryptedCodeVerifier.length);
    }

    public byte[] getCodeVerifierIv() {
        return Arrays.copyOf(codeVerifierIv, codeVerifierIv.length);
    }

    public String getRedirectUri() {
        return redirectUri;
    }

    public String getReturnPath() {
        return returnPath;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getConsumedAt() {
        return consumedAt;
    }

    public boolean isConsumed() {
        return consumedAt != null;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public void markConsumed(Instant now) {
        this.consumedAt = now;
    }

    @Override
    public String toString() {
        return "OAuthAuthStateEntity{userId=" + userId
                + ", consentRecordId=" + consentRecordId
                + ", providerCode=" + providerCode
                + ", consumed=" + isConsumed()
                + ", verifier=[REDACTED]}";
    }
}
