package com.finmind.consent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "consent_records")
public class ConsentRecordEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_code", nullable = false, length = 48)
    private ProviderCode providerCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 64)
    private ConsentPurpose purpose;

    @Column(name = "consent_version", nullable = false, length = 32)
    private String consentVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "granted_scopes", nullable = false, columnDefinition = "jsonb")
    private List<String> grantedScopes = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private ConsentStatus status;

    @Column(name = "idempotency_key", updatable = false)
    private UUID idempotencyKey;

    @Column(name = "granted_at", nullable = false, updatable = false)
    private Instant grantedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ConsentRecordEntity() {}

    public ConsentRecordEntity(
            UUID id,
            UUID userId,
            ProviderCode providerCode,
            ConsentPurpose purpose,
            String consentVersion,
            List<String> grantedScopes,
            UUID idempotencyKey,
            Instant grantedAt,
            Instant expiresAt) {
        this.id = id;
        this.userId = userId;
        this.providerCode = providerCode;
        this.purpose = purpose;
        this.consentVersion = consentVersion;
        this.grantedScopes = new ArrayList<>(grantedScopes);
        this.status = ConsentStatus.ACTIVE;
        this.idempotencyKey = idempotencyKey;
        this.grantedAt = grantedAt;
        this.expiresAt = expiresAt;
        this.createdAt = grantedAt;
        this.updatedAt = grantedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public ProviderCode getProviderCode() {
        return providerCode;
    }

    public ConsentPurpose getPurpose() {
        return purpose;
    }

    public String getConsentVersion() {
        return consentVersion;
    }

    public List<String> getGrantedScopes() {
        return List.copyOf(grantedScopes);
    }

    public ConsentStatus getStatus() {
        return status;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getGrantedAt() {
        return grantedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public boolean isEffectiveActive(Instant now) {
        return status == ConsentStatus.ACTIVE && (expiresAt == null || expiresAt.isAfter(now));
    }

    public void markExpired(Instant now) {
        if (this.status == ConsentStatus.ACTIVE) {
            this.status = ConsentStatus.EXPIRED;
            this.updatedAt = now;
        }
    }

    public void revoke(Instant now) {
        if (this.status != ConsentStatus.REVOKED) {
            this.status = ConsentStatus.REVOKED;
            this.revokedAt = now;
            this.updatedAt = now;
        }
    }
}
