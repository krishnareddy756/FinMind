package com.finmind.analytics.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "net_worth_snapshots")
public class NetWorthSnapshotEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "snapshot_date", nullable = false, updatable = false)
    private LocalDate snapshotDate;

    @Column(name = "reporting_currency", nullable = false, updatable = false, length = 3, columnDefinition = "bpchar(3)")
    private String reportingCurrency;

    @Column(name = "completeness_status", nullable = false, length = 16)
    private String completenessStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "missing_categories", nullable = false, columnDefinition = "jsonb")
    private String missingCategories;

    @Column(name = "total_assets", precision = 19, scale = 4)
    private BigDecimal totalAssets;

    @Column(name = "total_liabilities", precision = 19, scale = 4)
    private BigDecimal totalLiabilities;

    @Column(name = "net_worth_amount", precision = 19, scale = 4)
    private BigDecimal netWorthAmount;

    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected NetWorthSnapshotEntity() {}

    public NetWorthSnapshotEntity(
            UUID id,
            UUID userId,
            LocalDate snapshotDate,
            String reportingCurrency,
            String completenessStatus,
            String missingCategories,
            BigDecimal totalAssets,
            BigDecimal totalLiabilities,
            BigDecimal netWorthAmount,
            Instant now) {
        this.id = id;
        this.userId = userId;
        this.snapshotDate = snapshotDate;
        this.reportingCurrency = reportingCurrency;
        this.completenessStatus = completenessStatus;
        this.missingCategories = missingCategories;
        this.totalAssets = totalAssets;
        this.totalLiabilities = totalLiabilities;
        this.netWorthAmount = netWorthAmount;
        this.computedAt = now;
        this.createdAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public LocalDate getSnapshotDate() {
        return snapshotDate;
    }

    public String getReportingCurrency() {
        return reportingCurrency;
    }

    public String getCompletenessStatus() {
        return completenessStatus;
    }

    public String getMissingCategories() {
        return missingCategories;
    }

    public BigDecimal getTotalAssets() {
        return totalAssets;
    }

    public BigDecimal getTotalLiabilities() {
        return totalLiabilities;
    }

    public BigDecimal getNetWorthAmount() {
        return netWorthAmount;
    }
}
