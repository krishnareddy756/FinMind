package com.finmind.expense.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "budgets")
public class BudgetEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(name = "period_ym", nullable = false, updatable = false, length = 7, columnDefinition = "bpchar(7)")
    private String periodYm;

    @Column(name = "limit_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal limitAmount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3, columnDefinition = "bpchar(3)")
    private String currency;

    @Column(name = "rollover_enabled", nullable = false)
    private boolean rolloverEnabled;

    @Column(name = "idempotency_key", updatable = false)
    private UUID idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected BudgetEntity() {}

    public BudgetEntity(
            UUID id,
            UUID userId,
            UUID categoryId,
            String periodYm,
            BigDecimal limitAmount,
            String currency,
            boolean rolloverEnabled,
            UUID idempotencyKey,
            Instant now) {
        this.id = id;
        this.userId = userId;
        this.categoryId = categoryId;
        this.periodYm = periodYm;
        this.limitAmount = limitAmount;
        this.currency = currency;
        this.rolloverEnabled = rolloverEnabled;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public String getPeriodYm() {
        return periodYm;
    }

    public BigDecimal getLimitAmount() {
        return limitAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public boolean isRolloverEnabled() {
        return rolloverEnabled;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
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

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void updateLimitAndRollover(BigDecimal newLimit, boolean newRollover, Instant now) {
        this.limitAmount = newLimit;
        this.rolloverEnabled = newRollover;
        this.updatedAt = now;
    }

    public void reassignCategory(UUID newCategoryId, Instant now) {
        this.categoryId = newCategoryId;
        this.updatedAt = now;
    }

    public void softDelete(Instant now) {
        this.deletedAt = now;
        this.updatedAt = now;
    }
}
