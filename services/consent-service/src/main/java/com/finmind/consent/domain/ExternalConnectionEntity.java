package com.finmind.consent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "external_connections")
public class ExternalConnectionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "consent_record_id", nullable = false, updatable = false)
    private UUID consentRecordId;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_code", nullable = false, length = 48)
    private ProviderCode providerCode;

    @Column(name = "provider_account_ref", length = 128)
    private String providerAccountRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private ConnectionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_revoke_status", nullable = false, length = 24)
    private ProviderRevokeStatus providerRevokeStatus = ProviderRevokeStatus.NOT_APPLICABLE;

    @Column(name = "last_error_code", length = 64)
    private String lastErrorCode;

    @Column(name = "connected_at")
    private Instant connectedAt;

    @Column(name = "last_token_refresh_at")
    private Instant lastTokenRefreshAt;

    @Column(name = "disconnected_at")
    private Instant disconnectedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ExternalConnectionEntity() {}

    public ExternalConnectionEntity(
            UUID id, UUID userId, UUID consentRecordId, ProviderCode providerCode, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.consentRecordId = consentRecordId;
        this.providerCode = providerCode;
        this.status = ConnectionStatus.PENDING_AUTH;
        this.providerRevokeStatus = ProviderRevokeStatus.NOT_APPLICABLE;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public UUID getId() {
        return id;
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

    public String getProviderAccountRef() {
        return providerAccountRef;
    }

    public ConnectionStatus getStatus() {
        return status;
    }

    public ProviderRevokeStatus getProviderRevokeStatus() {
        return providerRevokeStatus;
    }

    public String getLastErrorCode() {
        return lastErrorCode;
    }

    public Instant getConnectedAt() {
        return connectedAt;
    }

    public Instant getLastTokenRefreshAt() {
        return lastTokenRefreshAt;
    }

    public Instant getDisconnectedAt() {
        return disconnectedAt;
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

    public void markConnected(String providerAccountRef, Instant now) {
        this.providerAccountRef = providerAccountRef;
        this.status = ConnectionStatus.CONNECTED;
        this.connectedAt = now;
        this.lastErrorCode = null;
        this.updatedAt = now;
    }

    public void markError(String sanitizedErrorCode, Instant now) {
        this.status = ConnectionStatus.ERROR;
        this.lastErrorCode = sanitizedErrorCode;
        this.updatedAt = now;
    }

    public void revoke(ProviderRevokeStatus revokeStatus, Instant now) {
        this.status = ConnectionStatus.REVOKED;
        this.providerRevokeStatus = revokeStatus;
        this.disconnectedAt = now;
        this.updatedAt = now;
    }
}
