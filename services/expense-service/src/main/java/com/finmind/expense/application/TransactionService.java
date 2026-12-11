package com.finmind.expense.application;

import com.finmind.common.finance.Money;
import com.finmind.common.web.FinMindApiException;
import com.finmind.expense.domain.ExpenseApiErrors;
import com.finmind.expense.api.ExpenseDtos.CreateTransactionRequest;
import com.finmind.expense.api.ExpenseDtos.CursorPageMeta;
import com.finmind.expense.api.ExpenseDtos.TransactionDto;
import com.finmind.expense.api.ExpenseDtos.TransactionListResponse;
import com.finmind.expense.domain.CategoryEntity;
import com.finmind.expense.domain.CsvSafetyUtil;
import com.finmind.expense.domain.DedupFingerprintCalculator;
import com.finmind.expense.domain.TransactionEntity;
import com.finmind.expense.domain.TransactionSourceType;
import com.finmind.expense.domain.TransactionType;
import com.finmind.expense.messaging.ExpenseOutboxEmitter;
import com.finmind.expense.repository.CategoryRepository;
import com.finmind.expense.repository.TransactionRepository;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Authoritative 5-type manual transaction ledger service (DEC-12, DEC-13, EXP-01..03, EXP-07, EXP-12).
 * Enforces strict JWT-subject user isolation, positive NUMERIC(19,4) amounts, optimistic locking,
 * idempotent creation, and atomic transactional outbox emission.
 */
@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);
    private static final DateTimeFormatter PERIOD_YM_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final Pattern POSITIVE_DECIMAL = Pattern.compile("^(?!0+(\\.0+)?$)\\d{1,15}(\\.\\d{1,4})?$");
    private static final Pattern ISO_CURRENCY = Pattern.compile("^[A-Z]{3}$");
    private static final Set<String> VALID_SORTS =
            Set.of("transactionDate:desc", "transactionDate:asc", "amount:desc", "amount:asc");

    private final TransactionRepository transactionRepository;
    private final CategoryRepository categoryRepository;
    private final ExpenseOutboxEmitter outboxEmitter;
    private final Clock clock;

    public TransactionService(
            TransactionRepository transactionRepository,
            CategoryRepository categoryRepository,
            ExpenseOutboxEmitter outboxEmitter,
            Clock clock) {
        this.transactionRepository = transactionRepository;
        this.categoryRepository = categoryRepository;
        this.outboxEmitter = outboxEmitter;
        this.clock = clock;
    }

    @Transactional
    public TransactionDto createTransaction(UUID userId, CreateTransactionRequest request, UUID idempotencyKey) {
        BigDecimal scaledAmount = parsePositiveAmount(request.amount());
        String currency = normalizeCurrency(request.currency());
        String merchant = normalizeOptionalText(request.merchant(), 160, "merchant");
        String note = normalizeOptionalText(request.note(), 500, "note");
        String investmentSymbolRef = normalizeOptionalText(request.investmentSymbolRef(), 64, "investmentSymbolRef");

        if (idempotencyKey != null) {
            Optional<TransactionEntity> existing =
                    transactionRepository.findByUserIdAndIdempotencyKeyAndDeletedAtIsNull(userId, idempotencyKey);
            if (existing.isPresent()) {
                TransactionEntity prior = existing.get();
                if (!matchesCreatePayload(
                        prior,
                        request.txType(),
                        scaledAmount,
                        currency,
                        request.transactionDate(),
                        request.categoryId(),
                        merchant,
                        note,
                        request.relatedTransactionId(),
                        investmentSymbolRef)) {
                    throw ExpenseApiErrors.of(
                            HttpStatus.CONFLICT,
                            "IDEMPOTENCY_KEY_CONFLICT",
                            "Idempotency-Key was already used with a different transaction payload.");
                }
                return toDto(prior, resolveCategoryNameMap(userId, List.of(prior)));
            }
        }

        CategoryEntity category = requireActiveCategory(userId, request.categoryId());
        if (request.relatedTransactionId() != null) {
            requireOwnedTransaction(userId, request.relatedTransactionId(), "Related transaction was not found.");
        }

        Instant now = clock.instant();
        UUID txId = UuidCreator.getTimeOrderedEpoch();
        String dedupFingerprint =
                DedupFingerprintCalculator.compute(userId, request.transactionDate(), scaledAmount, currency, merchant);

        TransactionEntity entity = new TransactionEntity(
                txId,
                userId,
                request.txType(),
                scaledAmount,
                currency,
                request.transactionDate(),
                category.getId(),
                merchant,
                note,
                TransactionSourceType.MANUAL,
                null,
                request.relatedTransactionId(),
                investmentSymbolRef,
                dedupFingerprint,
                idempotencyKey,
                now);
        TransactionEntity saved = transactionRepository.saveAndFlush(entity);

        String periodYm = PERIOD_YM_FORMATTER.format(saved.getTransactionDate());
        outboxEmitter.enqueueTransactionsChanged(
                saved.getId(),
                userId,
                "TRANSACTION_CREATED",
                Set.of(periodYm),
                Set.of(saved.getCurrency()),
                null,
                1);
        outboxEmitter.enqueueAuditEvent(
                saved.getId(),
                userId,
                "USER",
                "TRANSACTION_CREATED",
                "TRANSACTION",
                saved.getId().toString(),
                "SUCCESS",
                Map.of(
                        "txType", saved.getTxType().name(),
                        "currency", saved.getCurrency(),
                        "periodYm", periodYm,
                        "sourceType", saved.getSourceType().name()));

        log.info(
                "Created manual transaction (txId={}, userId={}, txType={}, currency={})",
                saved.getId(),
                userId,
                saved.getTxType(),
                saved.getCurrency());
        return toDto(saved, Map.of(category.getId(), category.getName()));
    }

    @Transactional(readOnly = true)
    public TransactionListResponse listTransactions(
            UUID userId,
            LocalDate fromDate,
            LocalDate toDate,
            UUID categoryId,
            TransactionType txType,
            String currency,
            TransactionSourceType sourceType,
            String queryText,
            String sortParam,
            Integer limitParam,
            String cursor) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "fromDate must be on or before toDate.");
        }
        String normalizedCurrency = null;
        if (currency != null && !currency.isBlank()) {
            normalizedCurrency = normalizeCurrency(currency);
        }
        if (queryText != null && queryText.length() > 120) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Search query q must be at most 120 characters.");
        }
        String sortKey = (sortParam == null || sortParam.isBlank()) ? "transactionDate:desc" : sortParam.trim();
        if (!VALID_SORTS.contains(sortKey)) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Unsupported sort parameter. Allowed: transactionDate:desc, transactionDate:asc, amount:desc, amount:asc.");
        }
        int limit = limitParam == null ? 25 : limitParam;
        if (limit < 1 || limit > 100) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "limit must be between 1 and 100.");
        }

        CursorToken decodedCursor = cursor != null && !cursor.isBlank() ? decodeCursor(cursor, sortKey) : null;
        Sort springSort = toSpringSort(sortKey);
        Specification<TransactionEntity> spec = buildFilterSpec(
                userId, fromDate, toDate, categoryId, txType, normalizedCurrency, sourceType, queryText, sortKey, decodedCursor);

        List<TransactionEntity> fetched =
                transactionRepository.findAll(spec, PageRequest.of(0, limit + 1, springSort)).getContent();
        boolean hasMore = fetched.size() > limit;
        List<TransactionEntity> pageRows = hasMore ? fetched.subList(0, limit) : fetched;
        Map<UUID, String> categoryNames = resolveCategoryNameMap(userId, pageRows);

        List<TransactionDto> items =
                pageRows.stream().map(tx -> toDto(tx, categoryNames)).toList();
        String nextCursor = hasMore && !pageRows.isEmpty()
                ? encodeCursor(sortKey, pageRows.get(pageRows.size() - 1))
                : null;

        return new TransactionListResponse(items, new CursorPageMeta(limit, items.size(), nextCursor, hasMore));
    }

    @Transactional(readOnly = true)
    public TransactionDto getTransaction(UUID userId, UUID transactionId) {
        TransactionEntity entity = requireOwnedTransaction(userId, transactionId, "Transaction was not found.");
        return toDto(entity, resolveCategoryNameMap(userId, List.of(entity)));
    }

    @Transactional
    public TransactionDto updateTransaction(
            UUID userId, UUID transactionId, JsonNode patchBody, Long ifMatchVersion) {
        if (patchBody == null || !patchBody.isObject()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Request body must be a JSON object.");
        }
        TransactionEntity entity = requireOwnedTransaction(userId, transactionId, "Transaction was not found.");

        Long bodyVersion = null;
        if (patchBody.has("expectedVersion") && !patchBody.get("expectedVersion").isNull()) {
            if (!patchBody.get("expectedVersion").isIntegralNumber()) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "expectedVersion must be a non-negative integer.");
            }
            bodyVersion = patchBody.get("expectedVersion").asLong();
        }
        Long expectedVersion = bodyVersion != null ? bodyVersion : ifMatchVersion;
        if (expectedVersion != null && !expectedVersion.equals(entity.getVersion())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Transaction was updated by another request; reload and retry.");
        }

        String priorPeriodYm = PERIOD_YM_FORMATTER.format(entity.getTransactionDate());
        String priorCurrency = entity.getCurrency();

        TransactionType txType = entity.getTxType();
        if (patchBody.has("txType")) {
            JsonNode node = patchBody.get("txType");
            if (node.isNull() || !node.isString()) {
                throw ExpenseApiErrors.of(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "txType must not be null.");
            }
            try {
                txType = TransactionType.valueOf(node.asString().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Unsupported txType value.");
            }
        }

        BigDecimal amount = entity.getAmount();
        if (patchBody.has("amount")) {
            JsonNode node = patchBody.get("amount");
            if (node.isNull() || !node.isString()) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "amount must be a positive decimal string.");
            }
            amount = parsePositiveAmount(node.asString());
        }

        String currency = entity.getCurrency();
        if (patchBody.has("currency")) {
            JsonNode node = patchBody.get("currency");
            if (node.isNull() || !node.isString()) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "currency must be a 3-letter ISO 4217 code.");
            }
            currency = normalizeCurrency(node.asString());
        }

        LocalDate transactionDate = entity.getTransactionDate();
        if (patchBody.has("transactionDate")) {
            JsonNode node = patchBody.get("transactionDate");
            if (node.isNull() || !node.isString()) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "transactionDate must be ISO YYYY-MM-DD.");
            }
            try {
                transactionDate = LocalDate.parse(node.asString().trim());
            } catch (DateTimeParseException ex) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "transactionDate must be valid ISO YYYY-MM-DD.");
            }
        }

        UUID categoryId = entity.getCategoryId();
        if (patchBody.has("categoryId")) {
            JsonNode node = patchBody.get("categoryId");
            if (node.isNull() || !node.isString()) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "categoryId must be a valid UUID.");
            }
            UUID parsedCatId = parseUuidField(node.asString(), "categoryId");
            requireActiveCategory(userId, parsedCatId);
            categoryId = parsedCatId;
        }

        String merchant = entity.getMerchant();
        if (patchBody.has("merchant")) {
            JsonNode node = patchBody.get("merchant");
            merchant = node.isNull() ? null : normalizeOptionalText(node.asString(), 160, "merchant");
        }

        String note = entity.getNote();
        if (patchBody.has("note")) {
            JsonNode node = patchBody.get("note");
            note = node.isNull() ? null : normalizeOptionalText(node.asString(), 500, "note");
        }

        UUID relatedTransactionId = entity.getRelatedTransactionId();
        if (patchBody.has("relatedTransactionId")) {
            JsonNode node = patchBody.get("relatedTransactionId");
            if (node.isNull()) {
                relatedTransactionId = null;
            } else {
                UUID parsedRelated = parseUuidField(node.asString(), "relatedTransactionId");
                if (parsedRelated.equals(entity.getId())) {
                    throw ExpenseApiErrors.of(
                            HttpStatus.BAD_REQUEST,
                            "VALIDATION_ERROR",
                            "A transaction cannot reference itself as relatedTransactionId.");
                }
                requireOwnedTransaction(userId, parsedRelated, "Related transaction was not found.");
                relatedTransactionId = parsedRelated;
            }
        }

        String investmentSymbolRef = entity.getInvestmentSymbolRef();
        if (patchBody.has("investmentSymbolRef")) {
            JsonNode node = patchBody.get("investmentSymbolRef");
            investmentSymbolRef =
                    node.isNull() ? null : normalizeOptionalText(node.asString(), 64, "investmentSymbolRef");
        }

        String dedupFingerprint =
                DedupFingerprintCalculator.compute(userId, transactionDate, amount, currency, merchant);
        entity.updateFields(
                txType,
                amount,
                currency,
                transactionDate,
                categoryId,
                merchant,
                note,
                relatedTransactionId,
                investmentSymbolRef,
                dedupFingerprint,
                clock.instant());
        TransactionEntity saved = transactionRepository.saveAndFlush(entity);

        Set<String> affectedPeriods = new LinkedHashSet<>();
        affectedPeriods.add(priorPeriodYm);
        affectedPeriods.add(PERIOD_YM_FORMATTER.format(saved.getTransactionDate()));

        Set<String> affectedCurrencies = new LinkedHashSet<>();
        affectedCurrencies.add(priorCurrency);
        affectedCurrencies.add(saved.getCurrency());

        outboxEmitter.enqueueTransactionsChanged(
                saved.getId(),
                userId,
                "TRANSACTION_UPDATED",
                affectedPeriods,
                affectedCurrencies,
                null,
                1);
        outboxEmitter.enqueueAuditEvent(
                saved.getId(),
                userId,
                "USER",
                "TRANSACTION_UPDATED",
                "TRANSACTION",
                saved.getId().toString(),
                "SUCCESS",
                Map.of(
                        "txType", saved.getTxType().name(),
                        "currency", saved.getCurrency(),
                        "version", saved.getVersion()));

        return toDto(saved, resolveCategoryNameMap(userId, List.of(saved)));
    }

    @Transactional
    public void deleteTransaction(UUID userId, UUID transactionId) {
        TransactionEntity entity = requireOwnedTransaction(userId, transactionId, "Transaction was not found.");
        entity.softDelete(clock.instant());
        transactionRepository.saveAndFlush(entity);

        String periodYm = PERIOD_YM_FORMATTER.format(entity.getTransactionDate());
        outboxEmitter.enqueueTransactionsChanged(
                entity.getId(),
                userId,
                "TRANSACTION_DELETED",
                Set.of(periodYm),
                Set.of(entity.getCurrency()),
                null,
                1);
        outboxEmitter.enqueueAuditEvent(
                entity.getId(),
                userId,
                "USER",
                "TRANSACTION_DELETED",
                "TRANSACTION",
                entity.getId().toString(),
                "SUCCESS",
                Map.of("txType", entity.getTxType().name(), "periodYm", periodYm));
    }

    @Transactional(readOnly = true)
    public List<TransactionDto> listAllForExport(
            UUID userId, LocalDate fromDate, LocalDate toDate, UUID categoryId, TransactionType txType) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "fromDate must be on or before toDate.");
        }
        Specification<TransactionEntity> spec = buildFilterSpec(
                userId, fromDate, toDate, categoryId, txType, null, null, null, "transactionDate:desc", null);
        List<TransactionEntity> rows =
                transactionRepository.findAll(spec, PageRequest.of(0, 10_000, toSpringSort("transactionDate:desc")))
                        .getContent();
        Map<UUID, String> categoryNames = resolveCategoryNameMap(userId, rows);
        return rows.stream().map(tx -> toDto(tx, categoryNames)).toList();
    }

    public String renderExportCsv(List<TransactionDto> transactions) {
        StringBuilder sb = new StringBuilder();
        sb.append(
                "id,transactionDate,txType,amount,currency,categoryName,merchant,note,sourceType,importBatchId,investmentSymbolRef,createdAt\n");
        for (TransactionDto tx : transactions) {
            sb.append(CsvSafetyUtil.safeCsvCell(tx.id().toString())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.transactionDate().toString())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.txType().name())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.amount())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.currency())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.categoryName())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.merchant())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.note())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.sourceType().name())).append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.importBatchId() != null ? tx.importBatchId().toString() : ""))
                    .append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.investmentSymbolRef()))
                    .append(',')
                    .append(CsvSafetyUtil.safeCsvCell(tx.createdAt().toString()))
                    .append('\n');
        }
        return sb.toString();
    }

    private CategoryEntity requireActiveCategory(UUID userId, UUID categoryId) {
        return categoryRepository
                .findVisibleByIdForUser(categoryId, userId)
                .filter(CategoryEntity::isActive)
                .orElseThrow(() -> ExpenseApiErrors.of(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Category was not found or is inactive."));
    }

    private TransactionEntity requireOwnedTransaction(UUID userId, UUID transactionId, String message) {
        return transactionRepository
                .findByIdAndUserIdAndDeletedAtIsNull(transactionId, userId)
                .orElseThrow(() -> ExpenseApiErrors.of(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", message));
    }

    private Map<UUID, String> resolveCategoryNameMap(UUID userId, List<TransactionEntity> rows) {
        if (rows.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> names = new HashMap<>();
        for (CategoryEntity cat : categoryRepository.findVisibleForUser(userId, null, true)) {
            names.put(cat.getId(), cat.getName());
        }
        return names;
    }

    private static TransactionDto toDto(TransactionEntity tx, Map<UUID, String> categoryNames) {
        return new TransactionDto(
                tx.getId(),
                tx.getTxType(),
                tx.getAmount().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP).toPlainString(),
                tx.getCurrency().trim(),
                tx.getTransactionDate(),
                tx.getCategoryId(),
                categoryNames.getOrDefault(tx.getCategoryId(), "Uncategorized"),
                tx.getMerchant(),
                tx.getNote(),
                tx.getSourceType(),
                tx.getImportBatchId(),
                tx.getRelatedTransactionId(),
                tx.getInvestmentSymbolRef(),
                tx.getVersion(),
                tx.getCreatedAt(),
                tx.getUpdatedAt());
    }

    private static BigDecimal parsePositiveAmount(String raw) {
        if (raw == null || !POSITIVE_DECIMAL.matcher(raw.trim()).matches()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "amount must be a strictly positive decimal string with up to 4 decimal places.");
        }
        BigDecimal bd = new BigDecimal(raw.trim()).setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
        if (bd.compareTo(BigDecimal.ZERO) <= 0) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "amount must be strictly greater than zero.");
        }
        return bd;
    }

    private static String normalizeCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return Money.DEFAULT_CURRENCY;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (!ISO_CURRENCY.matcher(upper).matches()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "UNSUPPORTED_CURRENCY",
                    "currency must be a valid 3-letter uppercase ISO 4217 code.");
        }
        return upper;
    }

    private static String normalizeOptionalText(String raw, int maxLen, String fieldName) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLen) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    fieldName + " must be at most " + maxLen + " characters.");
        }
        return trimmed;
    }

    private static UUID parseUuidField(String raw, String fieldName) {
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", fieldName + " must be a valid UUID.");
        }
    }

    private static boolean matchesCreatePayload(
            TransactionEntity prior,
            TransactionType txType,
            BigDecimal amount,
            String currency,
            LocalDate transactionDate,
            UUID categoryId,
            String merchant,
            String note,
            UUID relatedTransactionId,
            String investmentSymbolRef) {
        return prior.getTxType() == txType
                && prior.getAmount().compareTo(amount) == 0
                && prior.getCurrency().trim().equals(currency)
                && prior.getTransactionDate().equals(transactionDate)
                && prior.getCategoryId().equals(categoryId)
                && Objects.equals(prior.getMerchant(), merchant)
                && Objects.equals(prior.getNote(), note)
                && Objects.equals(prior.getRelatedTransactionId(), relatedTransactionId)
                && Objects.equals(prior.getInvestmentSymbolRef(), investmentSymbolRef);
    }

    private static Sort toSpringSort(String sortKey) {
        return switch (sortKey) {
            case "transactionDate:asc" -> Sort.by(Sort.Order.asc("transactionDate"), Sort.Order.asc("id"));
            case "amount:desc" -> Sort.by(Sort.Order.desc("amount"), Sort.Order.desc("id"));
            case "amount:asc" -> Sort.by(Sort.Order.asc("amount"), Sort.Order.asc("id"));
            default -> Sort.by(Sort.Order.desc("transactionDate"), Sort.Order.desc("id"));
        };
    }

    private static Specification<TransactionEntity> buildFilterSpec(
            UUID userId,
            LocalDate fromDate,
            LocalDate toDate,
            UUID categoryId,
            TransactionType txType,
            String currency,
            TransactionSourceType sourceType,
            String queryText,
            String sortKey,
            CursorToken cursor) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("userId"), userId));
            predicates.add(cb.isNull(root.get("deletedAt")));
            if (fromDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("transactionDate"), fromDate));
            }
            if (toDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("transactionDate"), toDate));
            }
            if (categoryId != null) {
                predicates.add(cb.equal(root.get("categoryId"), categoryId));
            }
            if (txType != null) {
                predicates.add(cb.equal(root.get("txType"), txType));
            }
            if (currency != null) {
                predicates.add(cb.equal(root.get("currency"), currency));
            }
            if (sourceType != null) {
                predicates.add(cb.equal(root.get("sourceType"), sourceType));
            }
            if (queryText != null && !queryText.isBlank()) {
                String pattern = "%" + queryText.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("merchant"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("note"), "")), pattern)));
            }
            if (cursor != null) {
                switch (sortKey) {
                    case "transactionDate:desc" -> {
                        LocalDate d = LocalDate.parse(cursor.sortValue());
                        predicates.add(cb.or(
                                cb.lessThan(root.get("transactionDate"), d),
                                cb.and(
                                        cb.equal(root.get("transactionDate"), d),
                                        cb.lessThan(root.get("id"), cursor.id()))));
                    }
                    case "transactionDate:asc" -> {
                        LocalDate d = LocalDate.parse(cursor.sortValue());
                        predicates.add(cb.or(
                                cb.greaterThan(root.get("transactionDate"), d),
                                cb.and(
                                        cb.equal(root.get("transactionDate"), d),
                                        cb.greaterThan(root.get("id"), cursor.id()))));
                    }
                    case "amount:desc" -> {
                        BigDecimal amt = new BigDecimal(cursor.sortValue());
                        predicates.add(cb.or(
                                cb.lessThan(root.get("amount"), amt),
                                cb.and(
                                        cb.equal(root.get("amount"), amt),
                                        cb.lessThan(root.get("id"), cursor.id()))));
                    }
                    case "amount:asc" -> {
                        BigDecimal amt = new BigDecimal(cursor.sortValue());
                        predicates.add(cb.or(
                                cb.greaterThan(root.get("amount"), amt),
                                cb.and(
                                        cb.equal(root.get("amount"), amt),
                                        cb.greaterThan(root.get("id"), cursor.id()))));
                    }
                    default -> throw new IllegalStateException("Unexpected sort key: " + sortKey);
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private record CursorToken(String sortKey, String sortValue, UUID id) {}

    private static String encodeCursor(String sortKey, TransactionEntity lastRow) {
        String val = sortKey.startsWith("amount")
                ? lastRow.getAmount().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP).toPlainString()
                : lastRow.getTransactionDate().toString();
        String raw = sortKey + "|" + val + "|" + lastRow.getId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static CursorToken decodeCursor(String encoded, String expectedSortKey) {
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(encoded.trim()), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|", 3);
            if (parts.length != 3 || !parts[0].equals(expectedSortKey)) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid or mismatched pagination cursor.");
            }
            if (expectedSortKey.startsWith("amount")) {
                new BigDecimal(parts[1]);
            } else {
                LocalDate.parse(parts[1]);
            }
            return new CursorToken(parts[0], parts[1], UUID.fromString(parts[2]));
        } catch (FinMindApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Malformed pagination cursor.");
        }
    }
}
