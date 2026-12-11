package com.finmind.expense.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "import_validation_errors")
public class ImportValidationErrorEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "staged_row_id", nullable = false, updatable = false)
    private UUID stagedRowId;

    @Column(name = "import_batch_id", nullable = false, updatable = false)
    private UUID importBatchId;

    @Column(name = "field_name", nullable = false, updatable = false, length = 64)
    private String fieldName;

    @Column(name = "error_code", nullable = false, updatable = false, length = 48)
    private String errorCode;

    @Column(name = "error_message", nullable = false, updatable = false, length = 300)
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImportValidationErrorEntity() {}

    public ImportValidationErrorEntity(
            UUID id,
            UUID stagedRowId,
            UUID importBatchId,
            String fieldName,
            String errorCode,
            String errorMessage,
            Instant createdAt) {
        this.id = id;
        this.stagedRowId = stagedRowId;
        this.importBatchId = importBatchId;
        this.fieldName = fieldName;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getStagedRowId() {
        return stagedRowId;
    }

    public UUID getImportBatchId() {
        return importBatchId;
    }

    public String getFieldName() {
        return fieldName;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
