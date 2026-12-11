package com.finmind.consent.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Strictly append-only compliance history for consent lifecycle transitions (A-SEC-14, OQ-54).
 */
@Entity
@Immutable
@Table(name = "consent_history")
public class ConsentHistoryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "consent_record_id", nullable = false, updatable = false)
    private UUID consentRecordId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_action", nullable = false, updatable = false, length = 32)
    private ConsentEventAction eventAction;

    @Column(name = "consent_version", nullable = false, updatable = false, length = 32)
    private String consentVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "scopes_snapshot", nullable = false, updatable = false, columnDefinition = "jsonb")
    private List<String> scopesSnapshot = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, updatable = false, length = 24)
    private ConsentActorType actorType;

    @Column(name = "correlation_id", nullable = false, updatable = false)
    private UUID correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ConsentHistoryEntity() {}

    public ConsentHistoryEntity(
            UUID id,
            UUID consentRecordId,
            UUID userId,
            ConsentEventAction eventAction,
            String consentVersion,
            List<String> scopesSnapshot,
            ConsentActorType actorType,
            UUID correlationId,
            Instant createdAt) {
        this.id = id;
        this.consentRecordId = consentRecordId;
        this.userId = userId;
        this.eventAction = eventAction;
        this.consentVersion = consentVersion;
        this.scopesSnapshot = new ArrayList<>(scopesSnapshot);
        this.actorType = actorType;
        this.correlationId = correlationId;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getConsentRecordId() {
        return consentRecordId;
    }

    public UUID getUserId() {
        return userId;
    }

    public ConsentEventAction getEventAction() {
        return eventAction;
    }

    public String getConsentVersion() {
        return consentVersion;
    }

    public List<String> getScopesSnapshot() {
        return List.copyOf(scopesSnapshot);
    }

    public ConsentActorType getActorType() {
        return actorType;
    }

    public UUID getCorrelationId() {
        return correlationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
