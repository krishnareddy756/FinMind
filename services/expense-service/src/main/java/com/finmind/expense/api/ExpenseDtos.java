package com.finmind.expense.api;

import com.finmind.expense.domain.CategoryType;
import com.finmind.expense.domain.DuplicateResolutionAction;
import com.finmind.expense.domain.ImportBatchStatus;
import com.finmind.expense.domain.ImportFileFormat;
import com.finmind.expense.domain.StagedRowStatus;
import com.finmind.expense.domain.TransactionSourceType;
import com.finmind.expense.domain.TransactionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ExpenseDtos {

    public static final String POSITIVE_DECIMAL_REGEX = "^(?!0+(\\.0+)?$)\\d{1,15}(\\.\\d{1,4})?$";
    public static final String CURRENCY_REGEX = "^[A-Z]{3}$";

    private ExpenseDtos() {}

    public record CursorPageMeta(int limit, int returnedCount, String nextCursor, boolean hasMore) {}

    public record OffsetPageMeta(int page, int size, long totalElements, int totalPages) {}

    public record CategoryDto(
            UUID id, String name, CategoryType categoryType, boolean isSystem, boolean isActive, long version) {}

    public record CategoryListResponse(List<CategoryDto> items) {}

    public record CreateCategoryRequest(
            @NotBlank @Size(min = 1, max = 80) String name, @NotNull CategoryType categoryType) {}

    public record UpdateCategoryRequest(
            @Size(min = 1, max = 80) String name, Boolean isActive, @PositiveOrZero Long expectedVersion) {}

    public record CreateTransactionRequest(
            @NotNull TransactionType txType,
            @NotBlank @Pattern(regexp = POSITIVE_DECIMAL_REGEX, message = "must be a positive decimal with up to 4 decimal places")
                    String amount,
            @Pattern(regexp = CURRENCY_REGEX, message = "must be a 3-letter uppercase ISO 4217 code")
                    String currency,
            @NotNull LocalDate transactionDate,
            @NotNull UUID categoryId,
            @Size(max = 160) String merchant,
            @Size(max = 500) String note,
            UUID relatedTransactionId,
            @Size(max = 64) String investmentSymbolRef) {}

    public record TransactionDto(
            UUID id,
            TransactionType txType,
            String amount,
            String currency,
            LocalDate transactionDate,
            UUID categoryId,
            String categoryName,
            String merchant,
            String note,
            TransactionSourceType sourceType,
            UUID importBatchId,
            UUID relatedTransactionId,
            String investmentSymbolRef,
            long version,
            Instant createdAt,
            Instant updatedAt) {}

    public record TransactionListResponse(List<TransactionDto> items, CursorPageMeta page) {}

    public record TransactionExportJsonResponse(List<TransactionDto> items) {}

    public record ImportBatchDto(
            UUID importId,
            ImportFileFormat fileFormat,
            String originalFilename,
            long fileSizeBytes,
            String sheetName,
            List<String> detectedSheets,
            List<String> detectedHeaders,
            List<Map<String, String>> sampleRows,
            ImportBatchStatus status,
            int totalRows,
            int acceptedRows,
            int rejectedRows,
            int duplicateRows,
            String duplicateRuleSummary,
            long version,
            Instant createdAt,
            Instant committedAt) {}

    public record ImportBatchListResponse(List<ImportBatchDto> items, CursorPageMeta page) {}

    public record ColumnMappingDto(
            @NotBlank String dateColumn,
            @NotBlank String amountColumn,
            String txTypeColumn,
            String categoryColumn,
            String merchantColumn,
            String noteColumn,
            String currencyColumn) {}

    public record ImportMappingRequest(
            @Size(max = 128) String sheetName,
            @Size(max = 16) String localeUsed,
            @Pattern(regexp = CURRENCY_REGEX, message = "must be a 3-letter uppercase ISO 4217 code")
                    String defaultCurrency,
            @Size(max = 32) String dateFormat,
            @NotNull @Valid ColumnMappingDto columnMapping,
            @PositiveOrZero Long expectedVersion) {}

    public record ImportValidationErrorDto(
            int rowNumber, String fieldName, String errorCode, String errorMessage) {}

    public record ImportStagedRowDto(
            UUID stagedRowId,
            int rowNumber,
            StagedRowStatus rowStatus,
            String parsedTxType,
            String parsedAmount,
            String parsedCurrency,
            LocalDate parsedDate,
            String parsedCategoryName,
            String parsedMerchant,
            UUID duplicateOfTxId,
            List<ImportValidationErrorDto> validationErrors) {}

    public record ImportPreviewResponse(
            ImportBatchDto batchSummary,
            String duplicateRuleSummary,
            List<ImportStagedRowDto> items,
            OffsetPageMeta page) {}

    public record DuplicateResolutionItem(
            @NotNull UUID stagedRowId, @NotNull DuplicateResolutionAction action) {}

    public record ImportCommitRequest(
            @NotNull Boolean acknowledgeRejectedRows,
            @NotNull @Valid List<DuplicateResolutionItem> duplicateResolutions,
            @PositiveOrZero Long expectedVersion) {}

    public record ImportCommitResponse(
            UUID importId,
            ImportBatchStatus status,
            int committedCount,
            int skippedDuplicateCount,
            int rejectedCount,
            Instant committedAt,
            String rejectionsReportUrl) {}

    public record ImportRejectionsJsonResponse(List<ImportValidationErrorDto> items) {}
}
