package com.finmind.consent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Strictly append-only centralized security & compliance audit event (ADR-008 / DMD-006 / A-MCS-07).
 * Protected by PostgreSQL REVOKE UPDATE/DELETE on consent_app AND DB-level append-only trigger.
 */
@Entity
@Immutable
@Table(name = "audit_events")
public class AuditEventEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", updatable = false)
    private UUID userId;

    @Column(name = "actor_type", nullable = false, updatable = false, length = 24)
    private String actorType;

    @Column(name = "source_service", nullable = false, updatable = false, length = 48)
    private String sourceService;

    @Column(name = "action", nullable = false, updatable = false, length = 96)
    private String action;

    @Column(name = "resource_type", nullable = false, updatable = false, length = 64)
    private String resourceType;

    @Column(name = "resource_id", updatable = false, length = 128)
    private String resourceId;

    @Column(name = "outcome", nullable = false, updatable = false, length = 16)
    private String outcome;

    @Column(name = "correlation_id", nullable = false, updatable = false)
    private UUID correlationId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "redacted_metadata", nullable = false, updatable = false, columnDefinition = "jsonb")
    private String redactedMetadata;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditEventEntity() {}

    public AuditEventEntity(
            UUID id,
            UUID userId,
            String actorType,
            String sourceService,
            String action,
            String resourceType,
            String resourceId,
            String outcome,
            UUID correlationId,
            String redactedMetadata,
            Instant occurredAt,
            Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.actorType = actorType;
        this.sourceService = sourceService;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.outcome = outcome;
        this.correlationId = correlationId;
        this.redactedMetadata = redactedMetadata != null ? redactedMetadata : "{}";
        this.occurredAt = occurredAt;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getActorType() {
        return actorType;
    }

    public String getSourceService() {
        return sourceService;
    }

    public String getAction() {
        return action;
    }

    public String getResourceType() {
        return resourceType;
    }

    public String getResourceId() {
        return resourceId;
    }

    public String getOutcome() {
        return outcome;
    }

    public UUID getCorrelationId() {
        return correlationId;
    }

    public String getRedactedMetadata() {
        return redactedMetadata;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
