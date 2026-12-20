package com.finmind.analytics.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "calculation_runs")
public class CalculationRunEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "calculation_type", nullable = false, updatable = false, length = 48)
    private String calculationType;

    @Column(name = "formula_version", nullable = false, updatable = false, length = 32)
    private String formulaVersion;

    @Column(name = "correlation_id", nullable = false, updatable = false)
    private UUID correlationId;

    @Column(name = "period_start", updatable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", updatable = false)
    private LocalDate periodEnd;

    @Column(name = "currency", nullable = false, updatable = false, length = 3, columnDefinition = "bpchar(3)")
    private String currency;

    @Column(name = "fx_rate_snapshot_id", updatable = false)
    private UUID fxRateSnapshotId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_summary", nullable = false, updatable = false, columnDefinition = "jsonb")
    private String inputSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "output_values", nullable = false, updatable = false, columnDefinition = "jsonb")
    private String outputValues;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CalculationRunEntity() {}

    public CalculationRunEntity(
            UUID id,
            UUID userId,
            String calculationType,
            String formulaVersion,
            UUID correlationId,
            LocalDate periodStart,
            LocalDate periodEnd,
            String currency,
            UUID fxRateSnapshotId,
            String inputSummary,
            String outputValues,
            Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.calculationType = calculationType;
        this.formulaVersion = formulaVersion;
        this.correlationId = correlationId;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.currency = currency;
        this.fxRateSnapshotId = fxRateSnapshotId;
        this.inputSummary = inputSummary;
        this.outputValues = outputValues;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getCalculationType() {
        return calculationType;
    }

    public String getFormulaVersion() {
        return formulaVersion;
    }

    public UUID getCorrelationId() {
        return correlationId;
    }
}
