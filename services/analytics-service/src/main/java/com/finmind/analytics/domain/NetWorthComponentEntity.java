package com.finmind.analytics.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "net_worth_components")
public class NetWorthComponentEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private UUID snapshotId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "component_kind", nullable = false, length = 16)
    private String componentKind;

    @Column(name = "asset_class", nullable = false, length = 48)
    private String assetClass;

    @Column(name = "source_service", nullable = false, length = 48)
    private String sourceService;

    @Column(name = "source_provider", length = 64)
    private String sourceProvider;

    @Column(name = "original_currency", nullable = false, length = 3, columnDefinition = "bpchar(3)")
    private String originalCurrency;

    @Column(name = "original_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal originalAmount;

    @Column(name = "reporting_currency", nullable = false, length = 3, columnDefinition = "bpchar(3)")
    private String reportingCurrency;

    @Column(name = "converted_amount", precision = 19, scale = 4)
    private BigDecimal convertedAmount;

    @Column(name = "fx_rate_snapshot_id")
    private UUID fxRateSnapshotId;

    @Column(name = "is_stale", nullable = false)
    private boolean isStale;

    @Column(name = "valuation_at")
    private Instant valuationAt;

    @Column(name = "retrieved_at", nullable = false)
    private Instant retrievedAt;

    protected NetWorthComponentEntity() {}

    public NetWorthComponentEntity(
            UUID id,
            UUID snapshotId,
            UUID userId,
            String componentKind,
            String assetClass,
            String sourceService,
            String sourceProvider,
            String originalCurrency,
            BigDecimal originalAmount,
            String reportingCurrency,
            BigDecimal convertedAmount,
            UUID fxRateSnapshotId,
            boolean isStale,
            Instant valuationAt,
            Instant retrievedAt) {
        this.id = id;
        this.snapshotId = snapshotId;
        this.userId = userId;
        this.componentKind = componentKind;
        this.assetClass = assetClass;
        this.sourceService = sourceService;
        this.sourceProvider = sourceProvider;
        this.originalCurrency = originalCurrency;
        this.originalAmount = originalAmount;
        this.reportingCurrency = reportingCurrency;
        this.convertedAmount = convertedAmount;
        this.fxRateSnapshotId = fxRateSnapshotId;
        this.isStale = isStale;
        this.valuationAt = valuationAt;
        this.retrievedAt = retrievedAt;
    }

    public UUID getId() {
        return id;
    }
}
