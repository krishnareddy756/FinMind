package com.finmind.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * User-scoped IAM-06 personal data export / account deletion request tracker (identity_db.data_rights_requests).
 * Execution remains explicitly gated until OQ-20, OQ-21, and OQ-22 policies receive formal approval (M3 Gate 4).
 */
@Entity
@Table(name = "data_rights_requests")
public class DataRightsRequestEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "request_type", nullable = false, updatable = false, length = 16)
    private String requestType;

    @Column(name = "status", nullable = false, length = 24)
    private String status;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private UUID idempotencyKey;

    @Column(name = "export_format", length = 16)
    private String exportFormat;

    @Column(name = "export_artifact_ref", length = 512)
    private String exportArtifactRef;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected DataRightsRequestEntity() {}

    public DataRightsRequestEntity(
            UUID id,
            UUID userId,
            String requestType,
            UUID idempotencyKey,
            String exportFormat,
            Instant requestedAt) {
        this.id = id;
        this.userId = userId;
        this.requestType = requestType;
        this.status = "REQUESTED";
        this.idempotencyKey = idempotencyKey;
        this.exportFormat = exportFormat;
        this.requestedAt = requestedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getRequestType() {
        return requestType;
    }

    public String getStatus() {
        return status;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getExportFormat() {
        return exportFormat;
    }

    public String getExportArtifactRef() {
        return exportArtifactRef;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
