package com.finmind.expense.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "import_batches")
public class ImportBatchEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "file_format", nullable = false, updatable = false, length = 16)
    private ImportFileFormat fileFormat;

    @Column(name = "original_filename", nullable = false, updatable = false, length = 255)
    private String originalFilename;

    @Column(name = "file_size_bytes", nullable = false, updatable = false)
    private long fileSizeBytes;

    @Column(name = "file_sha256", nullable = false, updatable = false, length = 64, columnDefinition = "bpchar(64)")
    private String fileSha256;

    @Column(name = "sheet_name", length = 128)
    private String sheetName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "detected_headers", nullable = false, columnDefinition = "jsonb")
    private String detectedHeadersJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "column_mapping", nullable = false, columnDefinition = "jsonb")
    private String columnMappingJson;

    @Column(name = "locale_used", nullable = false, length = 16)
    private String localeUsed;

    @Column(name = "raw_csv_content", columnDefinition = "text")
    private String rawCsvContent;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private ImportBatchStatus status;

    @Column(name = "total_rows", nullable = false)
    private int totalRows;

    @Column(name = "accepted_rows", nullable = false)
    private int acceptedRows;

    @Column(name = "rejected_rows", nullable = false)
    private int rejectedRows;

    @Column(name = "duplicate_rows", nullable = false)
    private int duplicateRows;

    @Column(name = "committed_count", nullable = false)
    private int committedCount;

    @Column(name = "skipped_duplicate_count", nullable = false)
    private int skippedDuplicateCount;

    @Column(name = "idempotency_key", unique = true)
    private UUID idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "committed_at")
    private Instant committedAt;

    protected ImportBatchEntity() {}

    public ImportBatchEntity(
            UUID id,
            UUID userId,
            ImportFileFormat fileFormat,
            String originalFilename,
            long fileSizeBytes,
            String fileSha256,
            String detectedHeadersJson,
            String rawCsvContent,
            int totalRows,
            Instant now) {
        this.id = id;
        this.userId = userId;
        this.fileFormat = fileFormat;
        this.originalFilename = originalFilename;
        this.fileSizeBytes = fileSizeBytes;
        this.fileSha256 = fileSha256;
        this.detectedHeadersJson = detectedHeadersJson;
        this.columnMappingJson = "{}";
        this.localeUsed = "en-IN";
        this.rawCsvContent = rawCsvContent;
        this.status = ImportBatchStatus.UPLOADED;
        this.totalRows = totalRows;
        this.acceptedRows = 0;
        this.rejectedRows = 0;
        this.duplicateRows = 0;
        this.committedCount = 0;
        this.skippedDuplicateCount = 0;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public ImportFileFormat getFileFormat() {
        return fileFormat;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public String getFileSha256() {
        return fileSha256;
    }

    public String getSheetName() {
        return sheetName;
    }

    public String getDetectedHeadersJson() {
        return detectedHeadersJson;
    }

    public String getColumnMappingJson() {
        return columnMappingJson;
    }

    public String getLocaleUsed() {
        return localeUsed;
    }

    public String getRawCsvContent() {
        return rawCsvContent;
    }

    public ImportBatchStatus getStatus() {
        return status;
    }

    public int getTotalRows() {
        return totalRows;
    }

    public int getAcceptedRows() {
        return acceptedRows;
    }

    public int getRejectedRows() {
        return rejectedRows;
    }

    public int getDuplicateRows() {
        return duplicateRows;
    }

    public int getCommittedCount() {
        return committedCount;
    }

    public int getSkippedDuplicateCount() {
        return skippedDuplicateCount;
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

    public Instant getCommittedAt() {
        return committedAt;
    }

    public void markPreviewReady(
            String sheetName,
            String localeUsed,
            String columnMappingJson,
            int totalRows,
            int acceptedRows,
            int rejectedRows,
            int duplicateRows,
            Instant now) {
        this.sheetName = sheetName;
        this.localeUsed = localeUsed;
        this.columnMappingJson = columnMappingJson;
        this.totalRows = totalRows;
        this.acceptedRows = acceptedRows;
        this.rejectedRows = rejectedRows;
        this.duplicateRows = duplicateRows;
        this.status = ImportBatchStatus.PREVIEW_READY;
        this.updatedAt = now;
    }

    public void markCommitted(UUID idempotencyKey, int committedCount, int skippedDuplicateCount, Instant now) {
        this.idempotencyKey = idempotencyKey;
        this.committedCount = committedCount;
        this.skippedDuplicateCount = skippedDuplicateCount;
        this.status = ImportBatchStatus.COMMITTED;
        this.rawCsvContent = null;
        this.committedAt = now;
        this.updatedAt = now;
    }
}
