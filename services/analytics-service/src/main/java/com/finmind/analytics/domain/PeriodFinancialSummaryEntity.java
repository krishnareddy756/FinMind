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
@Table(name = "period_financial_summaries")
public class PeriodFinancialSummaryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "period_start", nullable = false, updatable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private LocalDate periodEnd;

    @Column(name = "reporting_currency", nullable = false, updatable = false, length = 3, columnDefinition = "bpchar(3)")
    private String reportingCurrency;

    @Column(name = "total_income", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalIncome;

    @Column(name = "total_expenses", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalExpenses;

    @Column(name = "total_refunds", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalRefunds;

    @Column(name = "total_transfers", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalTransfers;

    @Column(name = "total_investments", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalInvestments;

    @Column(name = "net_cash_flow", nullable = false, precision = 19, scale = 4)
    private BigDecimal netCashFlow;

    @Column(name = "savings_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal savingsAmount;

    @Column(name = "savings_rate_pct", precision = 10, scale = 4)
    private BigDecimal savingsRatePct;

    @Column(name = "is_period_complete", nullable = false)
    private boolean isPeriodComplete;

    @Column(name = "coverage_disclosure", length = 255)
    private String coverageDisclosure;

    @Column(name = "formula_version", nullable = false, updatable = false, length = 32)
    private String formulaVersion;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "excluded_types_json", nullable = false, columnDefinition = "jsonb")
    private String excludedTypesJson;

    @Column(name = "fx_rate_snapshot_id")
    private UUID fxRateSnapshotId;

    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;

    protected PeriodFinancialSummaryEntity() {}

    public PeriodFinancialSummaryEntity(
            UUID id,
            UUID userId,
            LocalDate periodStart,
            LocalDate periodEnd,
            String reportingCurrency,
            BigDecimal totalIncome,
            BigDecimal totalExpenses,
            BigDecimal totalRefunds,
            BigDecimal totalTransfers,
            BigDecimal totalInvestments,
            BigDecimal netCashFlow,
            BigDecimal savingsAmount,
            BigDecimal savingsRatePct,
            boolean isPeriodComplete,
            String coverageDisclosure,
            String formulaVersion,
            String excludedTypesJson,
            UUID fxRateSnapshotId,
            Instant computedAt) {
        this.id = id;
        this.userId = userId;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
        this.reportingCurrency = reportingCurrency;
        this.totalIncome = totalIncome;
        this.totalExpenses = totalExpenses;
        this.totalRefunds = totalRefunds;
        this.totalTransfers = totalTransfers;
        this.totalInvestments = totalInvestments;
        this.netCashFlow = netCashFlow;
        this.savingsAmount = savingsAmount;
        this.savingsRatePct = savingsRatePct;
        this.isPeriodComplete = isPeriodComplete;
        this.coverageDisclosure = coverageDisclosure;
        this.formulaVersion = formulaVersion;
        this.excludedTypesJson = excludedTypesJson;
        this.fxRateSnapshotId = fxRateSnapshotId;
        this.computedAt = computedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public LocalDate getPeriodEnd() {
        return periodEnd;
    }

    public String getReportingCurrency() {
        return reportingCurrency;
    }

    public BigDecimal getTotalIncome() {
        return totalIncome;
    }

    public BigDecimal getTotalExpenses() {
        return totalExpenses;
    }

    public BigDecimal getTotalRefunds() {
        return totalRefunds;
    }

    public BigDecimal getTotalTransfers() {
        return totalTransfers;
    }

    public BigDecimal getTotalInvestments() {
        return totalInvestments;
    }

    public BigDecimal getNetCashFlow() {
        return netCashFlow;
    }

    public BigDecimal getSavingsAmount() {
        return savingsAmount;
    }

    public BigDecimal getSavingsRatePct() {
        return savingsRatePct;
    }

    public boolean isPeriodComplete() {
        return isPeriodComplete;
    }

    public String getCoverageDisclosure() {
        return coverageDisclosure;
    }

    public String getFormulaVersion() {
        return formulaVersion;
    }

    public Instant getComputedAt() {
        return computedAt;
    }

    public void updateTotals(
            BigDecimal totalIncome,
            BigDecimal totalExpenses,
            BigDecimal totalRefunds,
            BigDecimal totalTransfers,
            BigDecimal totalInvestments,
            BigDecimal netCashFlow,
            BigDecimal savingsAmount,
            BigDecimal savingsRatePct,
            boolean isPeriodComplete,
            String coverageDisclosure,
            String excludedTypesJson,
            Instant computedAt) {
        this.totalIncome = totalIncome;
        this.totalExpenses = totalExpenses;
        this.totalRefunds = totalRefunds;
        this.totalTransfers = totalTransfers;
        this.totalInvestments = totalInvestments;
        this.netCashFlow = netCashFlow;
        this.savingsAmount = savingsAmount;
        this.savingsRatePct = savingsRatePct;
        this.isPeriodComplete = isPeriodComplete;
        this.coverageDisclosure = coverageDisclosure;
        this.excludedTypesJson = excludedTypesJson;
        this.computedAt = computedAt;
    }
}
