package com.finmind.expense.application;

import com.finmind.common.finance.Money;
import com.finmind.expense.domain.ExpenseApiErrors;
import com.finmind.expense.api.ExpenseDtos.ColumnMappingDto;
import com.finmind.expense.api.ExpenseDtos.CursorPageMeta;
import com.finmind.expense.api.ExpenseDtos.DuplicateResolutionItem;
import com.finmind.expense.api.ExpenseDtos.ImportBatchDto;
import com.finmind.expense.api.ExpenseDtos.ImportBatchListResponse;
import com.finmind.expense.api.ExpenseDtos.ImportCommitRequest;
import com.finmind.expense.api.ExpenseDtos.ImportCommitResponse;
import com.finmind.expense.api.ExpenseDtos.ImportMappingRequest;
import com.finmind.expense.api.ExpenseDtos.ImportPreviewResponse;
import com.finmind.expense.api.ExpenseDtos.ImportStagedRowDto;
import com.finmind.expense.api.ExpenseDtos.ImportValidationErrorDto;
import com.finmind.expense.api.ExpenseDtos.OffsetPageMeta;
import com.finmind.expense.config.ExpensePolicyProperties;
import com.finmind.expense.domain.CategoryEntity;
import com.finmind.expense.domain.CsvSafetyUtil;
import com.finmind.expense.domain.DedupFingerprintCalculator;
import com.finmind.expense.domain.DuplicateMatchRuleEntity;
import com.finmind.expense.domain.DuplicateResolutionAction;
import com.finmind.expense.domain.ImportBatchEntity;
import com.finmind.expense.domain.ImportBatchStatus;
import com.finmind.expense.domain.ImportFileFormat;
import com.finmind.expense.domain.ImportStagedRowEntity;
import com.finmind.expense.domain.ImportValidationErrorEntity;
import com.finmind.expense.domain.StagedRowStatus;
import com.finmind.expense.domain.TransactionEntity;
import com.finmind.expense.domain.TransactionSourceType;
import com.finmind.expense.messaging.ExpenseOutboxEmitter;
import com.finmind.expense.repository.CategoryRepository;
import com.finmind.expense.repository.DuplicateMatchRuleRepository;
import com.finmind.expense.repository.ImportBatchRepository;
import com.finmind.expense.repository.ImportStagedRowRepository;
import com.finmind.expense.repository.ImportValidationErrorRepository;
import com.finmind.expense.repository.TransactionRepository;
import com.github.f4b6a3.uuid.UuidCreator;
import java.io.IOException;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Two-step CSV import staging, validation, deduplication, preview, and atomic idempotent commit service
 * (EXP-04, EXP-06, BR-07, BR-08, A-IMP-01..08, AC-04).
 * Staged records NEVER touch the transactions ledger until explicit user confirmation via commitImportBatch().
 */
@Service
public class CsvImportService {

    private static final Logger log = LoggerFactory.getLogger(CsvImportService.class);
    private static final DateTimeFormatter PERIOD_YM_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM");

    private final ImportBatchRepository importBatchRepository;
    private final ImportStagedRowRepository stagedRowRepository;
    private final ImportValidationErrorRepository validationErrorRepository;
    private final DuplicateMatchRuleRepository duplicateMatchRuleRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;
    private final CsvDocumentParser csvParser;
    private final CsvRowValidator rowValidator;
    private final ExpenseOutboxEmitter outboxEmitter;
    private final ExpensePolicyProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public CsvImportService(
            ImportBatchRepository importBatchRepository,
            ImportStagedRowRepository stagedRowRepository,
            ImportValidationErrorRepository validationErrorRepository,
            DuplicateMatchRuleRepository duplicateMatchRuleRepository,
            CategoryRepository categoryRepository,
            TransactionRepository transactionRepository,
            CsvDocumentParser csvParser,
            CsvRowValidator rowValidator,
            ExpenseOutboxEmitter outboxEmitter,
            ExpensePolicyProperties properties,
            JsonMapper jsonMapper,
            Clock clock) {
        this.importBatchRepository = importBatchRepository;
        this.stagedRowRepository = stagedRowRepository;
        this.validationErrorRepository = validationErrorRepository;
        this.duplicateMatchRuleRepository = duplicateMatchRuleRepository;
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
        this.csvParser = csvParser;
        this.rowValidator = rowValidator;
        this.outboxEmitter = outboxEmitter;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public ImportBatchDto uploadCsv(UUID userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_IMPORT_FILE", "A non-empty CSV file is required.");
        }
        long maxSizeBytes = properties.getExpense().getImportPolicy().getMaxFileSizeBytes();
        if (file.getSize() > maxSizeBytes) {
            throw ExpenseApiErrors.of(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "PAYLOAD_TOO_LARGE",
                    "Uploaded file exceeds maximum allowed size of " + maxSizeBytes + " bytes.");
        }
        String sanitizedFilename = CsvSafetyUtil.sanitizeFilename(file.getOriginalFilename());
        String lowerName = sanitizedFilename.toLowerCase(Locale.ROOT);
        if (!lowerName.endsWith(".csv")) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_IMPORT_FILE",
                    "Only UTF-8 .csv files are supported in this release (Excel .xlsx remains pending OQ-32).");
        }

        byte[] rawBytes;
        try {
            rawBytes = file.getBytes();
        } catch (IOException ex) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_IMPORT_FILE", "Unable to read uploaded file.");
        }
        if (rawBytes.length > maxSizeBytes) {
            throw ExpenseApiErrors.of(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "PAYLOAD_TOO_LARGE",
                    "Uploaded file exceeds maximum allowed size of " + maxSizeBytes + " bytes.");
        }

        String csvText = csvParser.decodeStrictUtf8(rawBytes);
        int maxRows = properties.getExpense().getImportPolicy().getMaxRows();
        CsvDocumentParser.ParsedCsvDocument parsed = csvParser.parseText(csvText, maxRows);

        Instant now = clock.instant();
        UUID batchId = UuidCreator.getTimeOrderedEpoch();
        String sha256 = DedupFingerprintCalculator.sha256Hex(rawBytes);
        String headersJson = jsonMapper.writeValueAsString(parsed.headers());

        ImportBatchEntity batch = new ImportBatchEntity(
                batchId,
                userId,
                ImportFileFormat.CSV,
                sanitizedFilename,
                rawBytes.length,
                sha256,
                headersJson,
                csvText,
                parsed.rows().size(),
                now);
        ImportBatchEntity saved = importBatchRepository.saveAndFlush(batch);

        outboxEmitter.enqueueAuditEvent(
                saved.getId(),
                userId,
                "USER",
                "IMPORT_BATCH_UPLOADED",
                "IMPORT_BATCH",
                saved.getId().toString(),
                "SUCCESS",
                Map.of(
                        "fileFormat", saved.getFileFormat().name(),
                        "fileSizeBytes", saved.getFileSizeBytes(),
                        "totalRows", saved.getTotalRows()));

        log.info(
                "Uploaded CSV import batch (importId={}, userId={}, totalRows={})",
                saved.getId(),
                userId,
                saved.getTotalRows());

        int sampleLimit = properties.getExpense().getImportPolicy().getSampleRowsLimit();
        List<Map<String, String>> sampleRows = parsed.rows().subList(0, Math.min(sampleLimit, parsed.rows().size()));
        return toBatchDto(saved, parsed.headers(), sampleRows, resolveDuplicateRule(userId).describeRule());
    }

    @Transactional(readOnly = true)
    public ImportBatchListResponse listBatches(UUID userId, Integer limitParam) {
        int limit = limitParam == null ? 20 : limitParam;
        if (limit < 1 || limit > 50) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "limit must be between 1 and 50.");
        }
        List<ImportBatchEntity> fetched =
                importBatchRepository.findByUserIdOrderByCreatedAtDescIdDesc(userId, PageRequest.of(0, limit + 1));
        boolean hasMore = fetched.size() > limit;
        List<ImportBatchEntity> pageRows = hasMore ? fetched.subList(0, limit) : fetched;
        String ruleSummary = resolveDuplicateRule(userId).describeRule();
        List<ImportBatchDto> dtos = pageRows.stream()
                .map(b -> toBatchDto(b, readHeaders(b), List.of(), ruleSummary))
                .toList();
        return new ImportBatchListResponse(dtos, new CursorPageMeta(limit, dtos.size(), null, hasMore));
    }

    @Transactional(readOnly = true)
    public ImportBatchDto getBatch(UUID userId, UUID importId) {
        ImportBatchEntity batch = requireOwnedBatch(userId, importId);
        return toBatchDto(batch, readHeaders(batch), List.of(), resolveDuplicateRule(userId).describeRule());
    }

    @Transactional
    public ImportBatchDto configureMappingAndStage(UUID userId, UUID importId, ImportMappingRequest request) {
        ImportBatchEntity batch = requireOwnedBatch(userId, importId);
        if (batch.getStatus() != ImportBatchStatus.UPLOADED && batch.getStatus() != ImportBatchStatus.PREVIEW_READY) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "IMPORT_INVALID_STATE",
                    "Column mapping can only be updated while batch is UPLOADED or PREVIEW_READY.");
        }
        if (request.expectedVersion() != null && !request.expectedVersion().equals(batch.getVersion())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Import batch was modified concurrently; refresh and retry.");
        }
        if (batch.getRawCsvContent() == null) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT, "IMPORT_INVALID_STATE", "Staged CSV content is no longer available.");
        }

        List<String> headers = readHeaders(batch);
        validateMappedColumnsExist(headers, request.columnMapping());

        String localeUsed =
                (request.localeUsed() == null || request.localeUsed().isBlank()) ? "en-IN" : request.localeUsed().trim();
        String defaultCurrency = (request.defaultCurrency() == null || request.defaultCurrency().isBlank())
                ? Money.DEFAULT_CURRENCY
                : request.defaultCurrency().trim().toUpperCase(Locale.ROOT);

        int maxRows = properties.getExpense().getImportPolicy().getMaxRows();
        CsvDocumentParser.ParsedCsvDocument parsed = csvParser.parseText(batch.getRawCsvContent(), maxRows);
        List<CategoryEntity> visibleCategories = categoryRepository.findVisibleForUser(userId, null, false);

        // Clear any prior staging rows/errors when re-mapping cleanly
        validationErrorRepository.deleteByImportBatchId(batch.getId());
        stagedRowRepository.deleteByImportBatchId(batch.getId());
        stagedRowRepository.flush();

        // First pass: parse/validate every row and collect candidate fingerprints
        List<CsvRowValidator.ParsedRowResult> parsedResults = new ArrayList<>(parsed.rows().size());
        Set<String> candidateFingerprints = new HashSet<>();
        for (Map<String, String> rawRow : parsed.rows()) {
            CsvRowValidator.ParsedRowResult res = rowValidator.validateRow(
                    rawRow,
                    request.columnMapping(),
                    localeUsed,
                    defaultCurrency,
                    request.dateFormat(),
                    visibleCategories);
            parsedResults.add(res);
            if (res.isValid()) {
                candidateFingerprints.add(DedupFingerprintCalculator.compute(
                        userId, res.transactionDate(), res.amount(), res.currency(), res.merchant()));
            }
        }

        Map<String, UUID> existingByFingerprint = new HashMap<>();
        if (!candidateFingerprints.isEmpty()) {
            for (TransactionEntity existing :
                    transactionRepository.findActiveByUserIdAndDedupFingerprintIn(userId, candidateFingerprints)) {
                existingByFingerprint.putIfAbsent(existing.getDedupFingerprint(), existing.getId());
            }
        }

        Instant now = clock.instant();
        Set<String> seenInBatchFingerprints = new HashSet<>();
        List<ImportStagedRowEntity> stagedEntities = new ArrayList<>(parsed.rows().size());
        List<ImportValidationErrorEntity> errorEntities = new ArrayList<>();

        int accepted = 0;
        int rejected = 0;
        int duplicates = 0;

        for (int i = 0; i < parsed.rows().size(); i++) {
            int rowNumber = i + 1;
            Map<String, String> rawRow = parsed.rows().get(i);
            CsvRowValidator.ParsedRowResult res = parsedResults.get(i);
            UUID stagedId = UuidCreator.getTimeOrderedEpoch();

            StagedRowStatus status;
            UUID duplicateOfTxId = null;
            String fingerprint = null;

            if (!res.isValid()) {
                status = StagedRowStatus.REJECTED;
                rejected++;
                for (CsvRowValidator.ValidationIssue issue : res.issues()) {
                    errorEntities.add(new ImportValidationErrorEntity(
                            UuidCreator.getTimeOrderedEpoch(),
                            stagedId,
                            batch.getId(),
                            issue.fieldName(),
                            issue.errorCode(),
                            issue.errorMessage(),
                            now));
                }
            } else {
                fingerprint = DedupFingerprintCalculator.compute(
                        userId, res.transactionDate(), res.amount(), res.currency(), res.merchant());
                UUID existingMatch = existingByFingerprint.get(fingerprint);
                if (existingMatch != null || !seenInBatchFingerprints.add(fingerprint)) {
                    status = StagedRowStatus.DUPLICATE_CANDIDATE;
                    duplicateOfTxId = existingMatch;
                    duplicates++;
                } else {
                    status = StagedRowStatus.ACCEPTED;
                    accepted++;
                }
            }

            stagedEntities.add(new ImportStagedRowEntity(
                    stagedId,
                    batch.getId(),
                    userId,
                    rowNumber,
                    status,
                    duplicateOfTxId,
                    res.txType(),
                    res.amount(),
                    res.currency(),
                    res.transactionDate(),
                    res.categoryId(),
                    res.categoryName(),
                    res.merchant(),
                    res.note(),
                    fingerprint,
                    jsonMapper.writeValueAsString(rawRow),
                    now));
        }

        stagedRowRepository.saveAll(stagedEntities);
        if (!errorEntities.isEmpty()) {
            validationErrorRepository.saveAll(errorEntities);
        }

        batch.markPreviewReady(
                request.sheetName(),
                localeUsed,
                jsonMapper.writeValueAsString(request.columnMapping()),
                parsed.rows().size(),
                accepted,
                rejected,
                duplicates,
                now);
        ImportBatchEntity saved = importBatchRepository.saveAndFlush(batch);

        log.info(
                "Staged CSV import preview (importId={}, total={}, accepted={}, duplicates={}, rejected={})",
                saved.getId(),
                saved.getTotalRows(),
                accepted,
                duplicates,
                rejected);

        return toBatchDto(saved, headers, List.of(), resolveDuplicateRule(userId).describeRule());
    }

    @Transactional(readOnly = true)
    public ImportPreviewResponse getPreview(
            UUID userId, UUID importId, StagedRowStatus rowStatus, int page, int size) {
        if (page < 0 || size < 1 || size > 200) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "page must be >= 0 and size between 1 and 200.");
        }
        ImportBatchEntity batch = requireOwnedBatch(userId, importId);
        PageRequest pageable = PageRequest.of(page, size);
        Page<ImportStagedRowEntity> rowPage = rowStatus == null
                ? stagedRowRepository.findByImportBatchIdAndUserIdOrderByRowNumberAsc(importId, userId, pageable)
                : stagedRowRepository.findByImportBatchIdAndUserIdAndRowStatusOrderByRowNumberAsc(
                        importId, userId, rowStatus, pageable);

        List<UUID> rowIds =
                rowPage.getContent().stream().map(ImportStagedRowEntity::getId).toList();
        Map<UUID, List<ImportValidationErrorDto>> errorsByRow = new HashMap<>();
        if (!rowIds.isEmpty()) {
            Map<UUID, Integer> rowNumberById = new HashMap<>();
            rowPage.getContent().forEach(r -> rowNumberById.put(r.getId(), r.getRowNumber()));
            for (ImportValidationErrorEntity err :
                    validationErrorRepository.findByImportBatchIdAndStagedRowIdInOrderByCreatedAtAsc(importId, rowIds)) {
                errorsByRow
                        .computeIfAbsent(err.getStagedRowId(), k -> new ArrayList<>())
                        .add(new ImportValidationErrorDto(
                                rowNumberById.getOrDefault(err.getStagedRowId(), 0),
                                err.getFieldName(),
                                err.getErrorCode(),
                                err.getErrorMessage()));
            }
        }

        List<ImportStagedRowDto> items = rowPage.getContent().stream()
                .map(r -> new ImportStagedRowDto(
                        r.getId(),
                        r.getRowNumber(),
                        r.getRowStatus(),
                        r.getParsedTxType() != null ? r.getParsedTxType().name() : null,
                        r.getParsedAmount() != null
                                ? r.getParsedAmount()
                                        .setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP)
                                        .toPlainString()
                                : null,
                        r.getParsedCurrency() != null ? r.getParsedCurrency().trim() : null,
                        r.getParsedDate(),
                        r.getParsedCategoryName(),
                        r.getParsedMerchant(),
                        r.getDuplicateOfTxId(),
                        errorsByRow.getOrDefault(r.getId(), List.of())))
                .toList();

        String ruleSummary = resolveDuplicateRule(userId).describeRule();
        ImportBatchDto batchSummary = toBatchDto(batch, readHeaders(batch), List.of(), ruleSummary);
        OffsetPageMeta pageMeta =
                new OffsetPageMeta(page, size, rowPage.getTotalElements(), rowPage.getTotalPages());
        return new ImportPreviewResponse(batchSummary, ruleSummary, items, pageMeta);
    }

    @Transactional
    public ImportCommitResponse commitImportBatch(
            UUID userId, UUID importId, UUID idempotencyKey, ImportCommitRequest request) {
        if (idempotencyKey == null) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Idempotency-Key header (UUID) is required to commit an import batch.");
        }
        ImportBatchEntity batch = requireOwnedBatch(userId, importId);

        if (batch.getStatus() == ImportBatchStatus.COMMITTED) {
            if (idempotencyKey.equals(batch.getIdempotencyKey())) {
                return buildCommitResponse(batch);
            }
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "IDEMPOTENCY_KEY_CONFLICT",
                    "Import batch was already committed under a different Idempotency-Key.");
        }

        if (batch.getStatus() != ImportBatchStatus.PREVIEW_READY) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "IMPORT_INVALID_STATE",
                    "Import batch must be mapped and previewed (PREVIEW_READY) before explicit commit.");
        }
        if (request.expectedVersion() != null && !request.expectedVersion().equals(batch.getVersion())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Import batch was modified concurrently; refresh and retry.");
        }

        if (batch.getRejectedRows() > 0 && !Boolean.TRUE.equals(request.acknowledgeRejectedRows())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "REJECTED_ROWS_ACKNOWLEDGEMENT_REQUIRED",
                    "Batch contains rejected rows. Explicit acknowledgeRejectedRows=true is required to commit valid rows (OQ-30).");
        }

        Map<UUID, DuplicateResolutionAction> resolutions = new LinkedHashMap<>();
        for (DuplicateResolutionItem item : request.duplicateResolutions()) {
            if (item.action() != DuplicateResolutionAction.SKIP_DUPLICATE
                    && item.action() != DuplicateResolutionAction.KEEP_BOTH) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST,
                        "VALIDATION_ERROR",
                        "Duplicate resolution action must be SKIP_DUPLICATE or KEEP_BOTH.");
            }
            resolutions.put(item.stagedRowId(), item.action());
        }

        List<ImportStagedRowEntity> allRows =
                stagedRowRepository.findByImportBatchIdAndUserIdOrderByRowNumberAsc(importId, userId);

        List<UUID> unresolvedDuplicateIds = new ArrayList<>();
        for (ImportStagedRowEntity row : allRows) {
            if (row.getRowStatus() == StagedRowStatus.DUPLICATE_CANDIDATE && !resolutions.containsKey(row.getId())) {
                unresolvedDuplicateIds.add(row.getId());
            }
        }
        if (!unresolvedDuplicateIds.isEmpty()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "UNRESOLVABLE_DUPLICATES",
                    "All " + unresolvedDuplicateIds.size()
                            + " duplicate candidate row(s) require an explicit SKIP_DUPLICATE or KEEP_BOTH resolution (BR-08).");
        }

        Instant now = clock.instant();
        List<TransactionEntity> toInsert = new ArrayList<>();
        Set<String> affectedPeriods = new LinkedHashSet<>();
        Set<String> affectedCurrencies = new LinkedHashSet<>();
        int skippedDuplicates = 0;

        for (ImportStagedRowEntity row : allRows) {
            if (row.getRowStatus() == StagedRowStatus.ACCEPTED) {
                toInsert.add(buildTransactionFromStaged(userId, batch.getId(), row, now));
                row.markCommitted(DuplicateResolutionAction.IMPORT);
                affectedPeriods.add(PERIOD_YM_FORMATTER.format(row.getParsedDate()));
                affectedCurrencies.add(row.getParsedCurrency().trim());
            } else if (row.getRowStatus() == StagedRowStatus.DUPLICATE_CANDIDATE) {
                DuplicateResolutionAction action = resolutions.get(row.getId());
                if (action == DuplicateResolutionAction.KEEP_BOTH) {
                    toInsert.add(buildTransactionFromStaged(userId, batch.getId(), row, now));
                    row.markCommitted(DuplicateResolutionAction.KEEP_BOTH);
                    affectedPeriods.add(PERIOD_YM_FORMATTER.format(row.getParsedDate()));
                    affectedCurrencies.add(row.getParsedCurrency().trim());
                } else {
                    row.markSkippedDuplicate();
                    skippedDuplicates++;
                }
            }
        }

        if (!toInsert.isEmpty()) {
            transactionRepository.saveAll(toInsert);
        }
        stagedRowRepository.saveAll(allRows);

        batch.markCommitted(idempotencyKey, toInsert.size(), skippedDuplicates, now);
        ImportBatchEntity savedBatch = importBatchRepository.saveAndFlush(batch);

        if (!toInsert.isEmpty()) {
            outboxEmitter.enqueueTransactionsChanged(
                    savedBatch.getId(),
                    userId,
                    "IMPORT_BATCH_COMMITTED",
                    affectedPeriods,
                    affectedCurrencies,
                    savedBatch.getId(),
                    toInsert.size());
        }
        outboxEmitter.enqueueAuditEvent(
                savedBatch.getId(),
                userId,
                "USER",
                "IMPORT_BATCH_COMMITTED",
                "IMPORT_BATCH",
                savedBatch.getId().toString(),
                "SUCCESS",
                Map.of(
                        "committedCount", toInsert.size(),
                        "skippedDuplicateCount", skippedDuplicates,
                        "rejectedCount", savedBatch.getRejectedRows()));

        log.info(
                "Committed CSV import batch (importId={}, committed={}, skippedDuplicates={}, rejected={})",
                savedBatch.getId(),
                toInsert.size(),
                skippedDuplicates,
                savedBatch.getRejectedRows());
        return buildCommitResponse(savedBatch);
    }

    @Transactional(readOnly = true)
    public List<ImportValidationErrorDto> listRejections(UUID userId, UUID importId) {
        requireOwnedBatch(userId, importId);
        List<ImportStagedRowEntity> rejectedRows =
                stagedRowRepository.findByImportBatchIdAndUserIdAndRowStatusOrderByRowNumberAsc(
                        importId, userId, StagedRowStatus.REJECTED);
        Map<UUID, Integer> rowNumberById = new HashMap<>();
        rejectedRows.forEach(r -> rowNumberById.put(r.getId(), r.getRowNumber()));

        return validationErrorRepository.findByImportBatchIdOrderByCreatedAtAsc(importId).stream()
                .map(err -> new ImportValidationErrorDto(
                        rowNumberById.getOrDefault(err.getStagedRowId(), 0),
                        err.getFieldName(),
                        err.getErrorCode(),
                        err.getErrorMessage()))
                .toList();
    }

    @Transactional(readOnly = true)
    public String renderRejectionsCsv(UUID userId, UUID importId) {
        requireOwnedBatch(userId, importId);
        List<ImportStagedRowEntity> rejectedRows =
                stagedRowRepository.findByImportBatchIdAndUserIdAndRowStatusOrderByRowNumberAsc(
                        importId, userId, StagedRowStatus.REJECTED);
        Map<UUID, ImportStagedRowEntity> rowById = new HashMap<>();
        rejectedRows.forEach(r -> rowById.put(r.getId(), r));

        StringBuilder sb = new StringBuilder();
        sb.append("rowNumber,fieldName,errorCode,errorMessage,rawRowData\n");
        for (ImportValidationErrorEntity err :
                validationErrorRepository.findByImportBatchIdOrderByCreatedAtAsc(importId)) {
            ImportStagedRowEntity row = rowById.get(err.getStagedRowId());
            int rowNumber = row != null ? row.getRowNumber() : 0;
            String rawData = row != null ? row.getRawRowDataJson() : "{}";
            sb.append(rowNumber).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(err.getFieldName())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(err.getErrorCode())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(err.getErrorMessage())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(rawData))
                    .append('\n');
        }
        return sb.toString();
    }

    private ImportBatchEntity requireOwnedBatch(UUID userId, UUID importId) {
        return importBatchRepository
                .findByIdAndUserId(importId, userId)
                .orElseThrow(() -> ExpenseApiErrors.of(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Import batch was not found."));
    }

    private DuplicateMatchRuleEntity resolveDuplicateRule(UUID userId) {
        return duplicateMatchRuleRepository
                .findFirstByUserIdAndActiveTrue(userId)
                .or(() -> duplicateMatchRuleRepository.findFirstByUserIdIsNullAndActiveTrue())
                .orElseThrow(() -> new IllegalStateException("Platform default duplicate_match_rules seed missing"));
    }

    private static TransactionEntity buildTransactionFromStaged(
            UUID userId, UUID batchId, ImportStagedRowEntity row, Instant now) {
        return new TransactionEntity(
                UuidCreator.getTimeOrderedEpoch(),
                userId,
                row.getParsedTxType(),
                row.getParsedAmount(),
                row.getParsedCurrency().trim(),
                row.getParsedDate(),
                row.getParsedCategoryId(),
                row.getParsedMerchant(),
                row.getParsedNote(),
                TransactionSourceType.CSV_IMPORT,
                batchId,
                null,
                null,
                row.getDedupFingerprint(),
                null,
                now);
    }

    private static ImportCommitResponse buildCommitResponse(ImportBatchEntity batch) {
        String rejectionsUrl = batch.getRejectedRows() > 0
                ? "/api/v1/imports/" + batch.getId() + "/rejections?format=CSV"
                : null;
        return new ImportCommitResponse(
                batch.getId(),
                batch.getStatus(),
                batch.getCommittedCount(),
                batch.getSkippedDuplicateCount(),
                batch.getRejectedRows(),
                batch.getCommittedAt(),
                rejectionsUrl);
    }

    private List<String> readHeaders(ImportBatchEntity batch) {
        try {
            return jsonMapper.readValue(batch.getDetectedHeadersJson(), new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static void validateMappedColumnsExist(List<String> headers, ColumnMappingDto mapping) {
        Set<String> headerSet = new HashSet<>(headers);
        requireHeader(headerSet, mapping.dateColumn(), "dateColumn", true);
        requireHeader(headerSet, mapping.amountColumn(), "amountColumn", true);
        requireHeader(headerSet, mapping.txTypeColumn(), "txTypeColumn", false);
        requireHeader(headerSet, mapping.categoryColumn(), "categoryColumn", false);
        requireHeader(headerSet, mapping.merchantColumn(), "merchantColumn", false);
        requireHeader(headerSet, mapping.noteColumn(), "noteColumn", false);
        requireHeader(headerSet, mapping.currencyColumn(), "currencyColumn", false);
    }

    private static void requireHeader(Set<String> headers, String colName, String field, boolean required) {
        if (colName == null || colName.isBlank()) {
            if (required) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", field + " is required.");
            }
            return;
        }
        if (!headers.contains(colName)) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    field + " references unknown CSV header '" + colName + "'.");
        }
    }

    private static ImportBatchDto toBatchDto(
            ImportBatchEntity batch,
            List<String> headers,
            List<Map<String, String>> sampleRows,
            String duplicateRuleSummary) {
        return new ImportBatchDto(
                batch.getId(),
                batch.getFileFormat(),
                batch.getOriginalFilename(),
                batch.getFileSizeBytes(),
                batch.getSheetName(),
                List.of(),
                headers,
                sampleRows,
                batch.getStatus(),
                batch.getTotalRows(),
                batch.getAcceptedRows(),
                batch.getRejectedRows(),
                batch.getDuplicateRows(),
                duplicateRuleSummary,
                batch.getVersion(),
                batch.getCreatedAt(),
                batch.getCommittedAt());
    }
}
