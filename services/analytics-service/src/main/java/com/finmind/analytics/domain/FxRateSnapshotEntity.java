package com.finmind.analytics.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "fx_rate_snapshots")
public class FxRateSnapshotEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "base_currency", nullable = false, updatable = false, length = 3, columnDefinition = "bpchar(3)")
    private String baseCurrency;

    @Column(name = "quote_currency", nullable = false, updatable = false, length = 3, columnDefinition = "bpchar(3)")
    private String quoteCurrency;

    @Column(name = "exchange_rate", nullable = false, updatable = false, precision = 18, scale = 8)
    private BigDecimal exchangeRate;

    @Column(name = "rate_source", nullable = false, updatable = false, length = 64)
    private String rateSource;

    @Column(name = "effective_at", nullable = false, updatable = false)
    private Instant effectiveAt;

    @Column(name = "retrieved_at", nullable = false, updatable = false)
    private Instant retrievedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FxRateSnapshotEntity() {}

    public FxRateSnapshotEntity(
            UUID id,
            String baseCurrency,
            String quoteCurrency,
            BigDecimal exchangeRate,
            String rateSource,
            Instant effectiveAt,
            Instant retrievedAt,
            Instant createdAt) {
        this.id = id;
        this.baseCurrency = baseCurrency;
        this.quoteCurrency = quoteCurrency;
        this.exchangeRate = exchangeRate;
        this.rateSource = rateSource;
        this.effectiveAt = effectiveAt;
        this.retrievedAt = retrievedAt;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public String getBaseCurrency() {
        return baseCurrency;
    }

    public String getQuoteCurrency() {
        return quoteCurrency;
    }

    public BigDecimal getExchangeRate() {
        return exchangeRate;
    }

    public String getRateSource() {
        return rateSource;
    }

    public Instant getEffectiveAt() {
        return effectiveAt;
    }

    public Instant getRetrievedAt() {
        return retrievedAt;
    }
}
