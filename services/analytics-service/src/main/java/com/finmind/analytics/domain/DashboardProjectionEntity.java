package com.finmind.analytics.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "dashboard_projections")
public class DashboardProjectionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "period_key", nullable = false, updatable = false, length = 32)
    private String periodKey;

    @Column(name = "reporting_currency", nullable = false, updatable = false, length = 3, columnDefinition = "bpchar(3)")
    private String reportingCurrency;

    @Column(name = "expense_source_status", nullable = false, length = 24)
    private String expenseSourceStatus;

    @Column(name = "portfolio_source_status", nullable = false, length = 24)
    private String portfolioSourceStatus;

    @Column(name = "is_partial", nullable = false)
    private boolean isPartial;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "widget_payload", nullable = false, columnDefinition = "jsonb")
    private String widgetPayload;

    @Column(name = "expense_as_of")
    private Instant expenseAsOf;

    @Column(name = "portfolio_as_of")
    private Instant portfolioAsOf;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DashboardProjectionEntity() {}

    public DashboardProjectionEntity(
            UUID id,
            UUID userId,
            String periodKey,
            String reportingCurrency,
            String expenseSourceStatus,
            String portfolioSourceStatus,
            boolean isPartial,
            String widgetPayload,
            Instant expenseAsOf,
            Instant portfolioAsOf,
            Instant now) {
        this.id = id;
        this.userId = userId;
        this.periodKey = periodKey;
        this.reportingCurrency = reportingCurrency;
        this.expenseSourceStatus = expenseSourceStatus;
        this.portfolioSourceStatus = portfolioSourceStatus;
        this.isPartial = isPartial;
        this.widgetPayload = widgetPayload;
        this.expenseAsOf = expenseAsOf;
        this.portfolioAsOf = portfolioAsOf;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getPeriodKey() {
        return periodKey;
    }

    public String getReportingCurrency() {
        return reportingCurrency;
    }

    public String getExpenseSourceStatus() {
        return expenseSourceStatus;
    }

    public String getPortfolioSourceStatus() {
        return portfolioSourceStatus;
    }

    public boolean isPartial() {
        return isPartial;
    }

    public String getWidgetPayload() {
        return widgetPayload;
    }

    public Instant getExpenseAsOf() {
        return expenseAsOf;
    }

    public Instant getPortfolioAsOf() {
        return portfolioAsOf;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void updateProjection(
            String expenseSourceStatus,
            String portfolioSourceStatus,
            boolean isPartial,
            String widgetPayload,
            Instant expenseAsOf,
            Instant now) {
        this.expenseSourceStatus = expenseSourceStatus;
        this.portfolioSourceStatus = portfolioSourceStatus;
        this.isPartial = isPartial;
        this.widgetPayload = widgetPayload;
        this.expenseAsOf = expenseAsOf;
        this.updatedAt = now;
    }
}
