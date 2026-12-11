package com.finmind.consent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

/**
 * KMS envelope-encrypted OAuth provider token vault record (ADR-008 / A-SEC-09 / AC-15).
 * Stores ONLY AES-256-GCM ciphertext, 96-bit nonces, and KMS-wrapped DEK — zero plaintext tokens ever persisted.
 * Physically hard-deleted inside the same ACID transaction as consent revocation or provider disconnect.
 */
@Entity
@Table(name = "encrypted_token_secrets")
public class EncryptedTokenSecretEntity {

    @Id
    @Column(name = "connection_id", nullable = false, updatable = false)
    private UUID connectionId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "kms_key_id", nullable = false, length = 256)
    private String kmsKeyId;

    @Column(name = "encrypted_dek", nullable = false)
    private byte[] encryptedDek;

    @Column(name = "access_token_ciphertext", nullable = false)
    private byte[] accessTokenCiphertext;

    @Column(name = "access_token_iv", nullable = false)
    private byte[] accessTokenIv;

    @Column(name = "refresh_token_ciphertext")
    private byte[] refreshTokenCiphertext;

    @Column(name = "refresh_token_iv")
    private byte[] refreshTokenIv;

    @Column(name = "access_token_expires_at")
    private Instant accessTokenExpiresAt;

    @Column(name = "refresh_token_expires_at")
    private Instant refreshTokenExpiresAt;

    @Column(name = "rotation_count", nullable = false)
    private int rotationCount;

    @Column(name = "last_rotated_at")
    private Instant lastRotatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected EncryptedTokenSecretEntity() {}

    public EncryptedTokenSecretEntity(
            UUID connectionId,
            UUID userId,
            String kmsKeyId,
            byte[] encryptedDek,
            byte[] accessTokenCiphertext,
            byte[] accessTokenIv,
            byte[] refreshTokenCiphertext,
            byte[] refreshTokenIv,
            Instant accessTokenExpiresAt,
            Instant refreshTokenExpiresAt,
            Instant now) {
        this.connectionId = connectionId;
        this.userId = userId;
        this.kmsKeyId = kmsKeyId;
        this.encryptedDek = Arrays.copyOf(encryptedDek, encryptedDek.length);
        this.accessTokenCiphertext = Arrays.copyOf(accessTokenCiphertext, accessTokenCiphertext.length);
        this.accessTokenIv = Arrays.copyOf(accessTokenIv, accessTokenIv.length);
        this.refreshTokenCiphertext =
                refreshTokenCiphertext != null ? Arrays.copyOf(refreshTokenCiphertext, refreshTokenCiphertext.length) : null;
        this.refreshTokenIv = refreshTokenIv != null ? Arrays.copyOf(refreshTokenIv, refreshTokenIv.length) : null;
        this.accessTokenExpiresAt = accessTokenExpiresAt;
        this.refreshTokenExpiresAt = refreshTokenExpiresAt;
        this.rotationCount = 0;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getConnectionId() {
        return connectionId;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getKmsKeyId() {
        return kmsKeyId;
    }

    public byte[] getEncryptedDek() {
        return Arrays.copyOf(encryptedDek, encryptedDek.length);
    }

    public byte[] getAccessTokenCiphertext() {
        return Arrays.copyOf(accessTokenCiphertext, accessTokenCiphertext.length);
    }

    public byte[] getAccessTokenIv() {
        return Arrays.copyOf(accessTokenIv, accessTokenIv.length);
    }

    public byte[] getRefreshTokenCiphertext() {
        return refreshTokenCiphertext != null
                ? Arrays.copyOf(refreshTokenCiphertext, refreshTokenCiphertext.length)
                : null;
    }

    public byte[] getRefreshTokenIv() {
        return refreshTokenIv != null ? Arrays.copyOf(refreshTokenIv, refreshTokenIv.length) : null;
    }

    public Instant getAccessTokenExpiresAt() {
        return accessTokenExpiresAt;
    }

    public Instant getRefreshTokenExpiresAt() {
        return refreshTokenExpiresAt;
    }

    public int getRotationCount() {
        return rotationCount;
    }

    public Instant getLastRotatedAt() {
        return lastRotatedAt;
    }

    public void rotateTokens(
            String newKmsKeyId,
            byte[] newEncryptedDek,
            byte[] newAccessCiphertext,
            byte[] newAccessIv,
            byte[] newRefreshCiphertext,
            byte[] newRefreshIv,
            Instant newAccessExpiresAt,
            Instant newRefreshExpiresAt,
            Instant now) {
        this.kmsKeyId = newKmsKeyId;
        this.encryptedDek = Arrays.copyOf(newEncryptedDek, newEncryptedDek.length);
        this.accessTokenCiphertext = Arrays.copyOf(newAccessCiphertext, newAccessCiphertext.length);
        this.accessTokenIv = Arrays.copyOf(newAccessIv, newAccessIv.length);
        this.refreshTokenCiphertext =
                newRefreshCiphertext != null ? Arrays.copyOf(newRefreshCiphertext, newRefreshCiphertext.length) : null;
        this.refreshTokenIv = newRefreshIv != null ? Arrays.copyOf(newRefreshIv, newRefreshIv.length) : null;
        this.accessTokenExpiresAt = newAccessExpiresAt;
        this.refreshTokenExpiresAt = newRefreshExpiresAt;
        this.rotationCount += 1;
        this.lastRotatedAt = now;
        this.updatedAt = now;
    }

    @Override
    public String toString() {
        return "EncryptedTokenSecretEntity{connectionId=" + connectionId
                + ", userId=" + userId
                + ", kmsKeyId=" + kmsKeyId
                + ", rotationCount=" + rotationCount
                + ", secrets=[REDACTED]}";
    }
}
