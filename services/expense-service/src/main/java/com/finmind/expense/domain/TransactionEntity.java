package com.finmind.expense.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "transactions")
public class TransactionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tx_type", nullable = false, length = 32)
    private TransactionType txType;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "bpchar(3)")
    private String currency;

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "merchant", length = 160)
    private String merchant;

    @Column(name = "note", length = 500)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, updatable = false, length = 24)
    private TransactionSourceType sourceType;

    @Column(name = "import_batch_id", updatable = false)
    private UUID importBatchId;

    @Column(name = "related_transaction_id")
    private UUID relatedTransactionId;

    @Column(name = "investment_symbol_ref", length = 64)
    private String investmentSymbolRef;

    @Column(name = "external_source_ref", length = 128)
    private String externalSourceRef;

    @Column(name = "dedup_fingerprint", length = 64, columnDefinition = "bpchar(64)")
    private String dedupFingerprint;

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

    protected TransactionEntity() {}

    public TransactionEntity(
            UUID id,
            UUID userId,
            TransactionType txType,
            BigDecimal amount,
            String currency,
            LocalDate transactionDate,
            UUID categoryId,
            String merchant,
            String note,
            TransactionSourceType sourceType,
            UUID importBatchId,
            UUID relatedTransactionId,
            String investmentSymbolRef,
            String dedupFingerprint,
            UUID idempotencyKey,
            Instant now) {
        this.id = id;
        this.userId = userId;
        this.txType = txType;
        this.amount = amount;
        this.currency = currency;
        this.transactionDate = transactionDate;
        this.categoryId = categoryId;
        this.merchant = merchant;
        this.note = note;
        this.sourceType = sourceType;
        this.importBatchId = importBatchId;
        this.relatedTransactionId = relatedTransactionId;
        this.investmentSymbolRef = investmentSymbolRef;
        this.dedupFingerprint = dedupFingerprint;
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

    public TransactionType getTxType() {
        return txType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getTransactionDate() {
        return transactionDate;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public String getMerchant() {
        return merchant;
    }

    public String getNote() {
        return note;
    }

    public TransactionSourceType getSourceType() {
        return sourceType;
    }

    public UUID getImportBatchId() {
        return importBatchId;
    }

    public UUID getRelatedTransactionId() {
        return relatedTransactionId;
    }

    public String getInvestmentSymbolRef() {
        return investmentSymbolRef;
    }

    public String getExternalSourceRef() {
        return externalSourceRef;
    }

    public String getDedupFingerprint() {
        return dedupFingerprint;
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

    public void updateFields(
            TransactionType txType,
            BigDecimal amount,
            String currency,
            LocalDate transactionDate,
            UUID categoryId,
            String merchant,
            String note,
            UUID relatedTransactionId,
            String investmentSymbolRef,
            String dedupFingerprint,
            Instant now) {
        this.txType = txType;
        this.amount = amount;
        this.currency = currency;
        this.transactionDate = transactionDate;
        this.categoryId = categoryId;
        this.merchant = merchant;
        this.note = note;
        this.relatedTransactionId = relatedTransactionId;
        this.investmentSymbolRef = investmentSymbolRef;
        this.dedupFingerprint = dedupFingerprint;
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

    @Override
    public String toString() {
        return "TransactionEntity{id=" + id
                + ", userId=" + userId
                + ", txType=" + txType
                + ", currency=" + currency
                + ", date=" + transactionDate
                + ", sourceType=" + sourceType
                + ", version=" + version + "}";
    }
}
