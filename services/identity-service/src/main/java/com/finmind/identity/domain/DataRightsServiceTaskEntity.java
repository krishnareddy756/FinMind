package com.finmind.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "data_rights_service_tasks")
public class DataRightsServiceTaskEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "target_service", nullable = false, updatable = false, length = 64)
    private String targetService;

    @Column(name = "status", nullable = false, length = 24)
    private String status;

    @Column(name = "artifact_ref", length = 512)
    private String artifactRef;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DataRightsServiceTaskEntity() {}

    public DataRightsServiceTaskEntity(UUID id, UUID requestId, String targetService, Instant now) {
        this.id = id;
        this.requestId = requestId;
        this.targetService = targetService;
        this.status = "PENDING";
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public String getTargetService() {
        return targetService;
    }

    public String getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
