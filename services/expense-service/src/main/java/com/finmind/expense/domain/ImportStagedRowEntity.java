package com.finmind.expense.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "import_staged_rows")
public class ImportStagedRowEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "import_batch_id", nullable = false, updatable = false)
    private UUID importBatchId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "row_number", nullable = false, updatable = false)
    private int rowNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "row_status", nullable = false, length = 24)
    private StagedRowStatus rowStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution_action", length = 24)
    private DuplicateResolutionAction resolutionAction;

    @Column(name = "duplicate_of_tx_id")
    private UUID duplicateOfTxId;

    @Enumerated(EnumType.STRING)
    @Column(name = "parsed_tx_type", length = 32)
    private TransactionType parsedTxType;

    @Column(name = "parsed_amount", precision = 19, scale = 4)
    private BigDecimal parsedAmount;

    @Column(name = "parsed_currency", length = 3, columnDefinition = "bpchar(3)")
    private String parsedCurrency;

    @Column(name = "parsed_date")
    private LocalDate parsedDate;

    @Column(name = "parsed_category_id")
    private UUID parsedCategoryId;

    @Column(name = "parsed_category_name", length = 80)
    private String parsedCategoryName;

    @Column(name = "parsed_merchant", length = 160)
    private String parsedMerchant;

    @Column(name = "parsed_note", length = 500)
    private String parsedNote;

    @Column(name = "dedup_fingerprint", length = 64, columnDefinition = "bpchar(64)")
    private String dedupFingerprint;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_row_data", nullable = false, columnDefinition = "jsonb")
    private String rawRowDataJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImportStagedRowEntity() {}

    public ImportStagedRowEntity(
            UUID id,
            UUID importBatchId,
            UUID userId,
            int rowNumber,
            StagedRowStatus rowStatus,
            UUID duplicateOfTxId,
            TransactionType parsedTxType,
            BigDecimal parsedAmount,
            String parsedCurrency,
            LocalDate parsedDate,
            UUID parsedCategoryId,
            String parsedCategoryName,
            String parsedMerchant,
            String parsedNote,
            String dedupFingerprint,
            String rawRowDataJson,
            Instant createdAt) {
        this.id = id;
        this.importBatchId = importBatchId;
        this.userId = userId;
        this.rowNumber = rowNumber;
        this.rowStatus = rowStatus;
        this.duplicateOfTxId = duplicateOfTxId;
        this.parsedTxType = parsedTxType;
        this.parsedAmount = parsedAmount;
        this.parsedCurrency = parsedCurrency;
        this.parsedDate = parsedDate;
        this.parsedCategoryId = parsedCategoryId;
        this.parsedCategoryName = parsedCategoryName;
        this.parsedMerchant = parsedMerchant;
        this.parsedNote = parsedNote;
        this.dedupFingerprint = dedupFingerprint;
        this.rawRowDataJson = rawRowDataJson;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getImportBatchId() {
        return importBatchId;
    }

    public UUID getUserId() {
        return userId;
    }

    public int getRowNumber() {
        return rowNumber;
    }

    public StagedRowStatus getRowStatus() {
        return rowStatus;
    }

    public DuplicateResolutionAction getResolutionAction() {
        return resolutionAction;
    }

    public UUID getDuplicateOfTxId() {
        return duplicateOfTxId;
    }

    public TransactionType getParsedTxType() {
        return parsedTxType;
    }

    public BigDecimal getParsedAmount() {
        return parsedAmount;
    }

    public String getParsedCurrency() {
        return parsedCurrency;
    }

    public LocalDate getParsedDate() {
        return parsedDate;
    }

    public UUID getParsedCategoryId() {
        return parsedCategoryId;
    }

    public String getParsedCategoryName() {
        return parsedCategoryName;
    }

    public String getParsedMerchant() {
        return parsedMerchant;
    }

    public String getParsedNote() {
        return parsedNote;
    }

    public String getDedupFingerprint() {
        return dedupFingerprint;
    }

    public String getRawRowDataJson() {
        return rawRowDataJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void markCommitted(DuplicateResolutionAction action) {
        this.resolutionAction = action;
        this.rowStatus = StagedRowStatus.COMMITTED;
    }

    public void markSkippedDuplicate() {
        this.resolutionAction = DuplicateResolutionAction.SKIP_DUPLICATE;
    }
}
