package com.finmind.expense.application;

import com.finmind.common.finance.Money;
import com.finmind.common.finance.PeriodYm;
import com.finmind.expense.api.BudgetSummaryDtos.*;
import com.finmind.expense.api.ExpenseDtos;
import com.finmind.expense.domain.BudgetEntity;
import com.finmind.expense.domain.CategoryEntity;
import com.finmind.expense.domain.CategoryType;
import com.finmind.expense.domain.ExpenseApiErrors;
import com.finmind.expense.domain.TransactionType;
import com.finmind.expense.messaging.ExpenseOutboxEmitter;
import com.finmind.expense.repository.BudgetRepository;
import com.finmind.expense.repository.CategoryRepository;
import com.finmind.expense.repository.TransactionRepository;
import com.finmind.expense.repository.TransactionRepository.CurrencyCategoryAggregate;
import com.github.f4b6a3.uuid.UuidCreator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deterministic monthly budget management and utilization calculator (EXP-09, DEC-12, OQ-33, OQ-34).
 * Uses exact BigDecimal arithmetic only; rollover remains explicitly gated under OQ-33.
 */
@Service
public class BudgetService {

    private static final Logger log = LoggerFactory.getLogger(BudgetService.class);
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal ZERO_SCALED = BigDecimal.ZERO.setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
    private static final Pattern POSITIVE_DECIMAL = Pattern.compile(ExpenseDtos.POSITIVE_DECIMAL_REGEX);
    private static final Pattern CURRENCY_PATTERN = Pattern.compile(ExpenseDtos.CURRENCY_REGEX);

    private final BudgetRepository budgetRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;
    private final ExpenseOutboxEmitter outboxEmitter;
    private final Clock clock;

    public BudgetService(
            BudgetRepository budgetRepository,
            CategoryRepository categoryRepository,
            TransactionRepository transactionRepository,
            ExpenseOutboxEmitter outboxEmitter,
            Clock clock) {
        this.budgetRepository = budgetRepository;
        this.categoryRepository = categoryRepository;
        this.transactionRepository = transactionRepository;
        this.outboxEmitter = outboxEmitter;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public BudgetListResponse listBudgets(UUID userId, String periodYmParam) {
        String normalizedPeriod = periodYmParam != null && !periodYmParam.isBlank()
                ? parsePeriodYm(periodYmParam).value()
                : null;
        List<BudgetEntity> rows = budgetRepository.findActiveForUser(userId, normalizedPeriod);
        Map<UUID, String> categoryNames = loadCategoryNameMap(userId);

        List<BudgetDto> items = rows.stream()
                .map(b -> toDto(b, categoryNames))
                .sorted(Comparator.comparing(BudgetDto::periodYm, Comparator.reverseOrder())
                        .thenComparing(b -> b.categoryId() == null ? 0 : 1)
                        .thenComparing(b -> b.categoryName() != null ? b.categoryName() : ""))
                .toList();
        return new BudgetListResponse(items);
    }

    @Transactional
    public BudgetDto createBudget(UUID userId, CreateBudgetRequest request, UUID idempotencyKey) {
        PeriodYm period = parsePeriodYm(request.periodYm());
        BigDecimal limitAmount = parsePositiveLimit(request.limitAmount());
        String currency = normalizeCurrency(request.currency());

        if (Boolean.TRUE.equals(request.rolloverEnabled())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "BUDGET_ROLLOVER_NOT_APPROVED",
                    "Budget rollover policy is gated pending Product-Owner approval (OQ-33). Set rolloverEnabled to false.");
        }

        if (idempotencyKey != null) {
            Optional<BudgetEntity> priorOpt =
                    budgetRepository.findByUserIdAndIdempotencyKeyAndDeletedAtIsNull(userId, idempotencyKey);
            if (priorOpt.isPresent()) {
                BudgetEntity prior = priorOpt.get();
                if (!matchesCreateRequest(prior, request.categoryId(), period.value(), limitAmount, currency)) {
                    throw ExpenseApiErrors.of(
                            HttpStatus.CONFLICT,
                            "IDEMPOTENCY_KEY_CONFLICT",
                            "Idempotency-Key was already used with a different budget payload.");
                }
                return toDto(prior, loadCategoryNameMap(userId));
            }
        }

        String categoryName = null;
        if (request.categoryId() != null) {
            CategoryEntity category = categoryRepository
                    .findVisibleByIdForUser(request.categoryId(), userId)
                    .filter(CategoryEntity::isActive)
                    .orElseThrow(() -> ExpenseApiErrors.of(
                            HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Category was not found or is inactive."));
            if (category.getCategoryType() != CategoryType.EXPENSE
                    && category.getCategoryType() != CategoryType.GENERAL) {
                throw ExpenseApiErrors.of(
                        HttpStatus.BAD_REQUEST,
                        "VALIDATION_ERROR",
                        "Spending budgets can only be assigned to EXPENSE or GENERAL categories.");
            }
            categoryName = category.getName();
            if (budgetRepository.existsActiveCategoryBudget(userId, category.getId(), period.value())) {
                throw ExpenseApiErrors.of(
                        HttpStatus.CONFLICT,
                        "DUPLICATE_RESOURCE",
                        "An active budget already exists for this category and period.");
            }
        } else if (budgetRepository.existsActiveOverallBudget(userId, period.value())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "DUPLICATE_RESOURCE",
                    "An active overall monthly budget already exists for period " + period.value() + ".");
        }

        Instant now = clock.instant();
        BudgetEntity entity = new BudgetEntity(
                UuidCreator.getTimeOrderedEpoch(),
                userId,
                request.categoryId(),
                period.value(),
                limitAmount,
                currency,
                false,
                idempotencyKey,
                now);

        BudgetEntity saved;
        try {
            saved = budgetRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException ex) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "DUPLICATE_RESOURCE",
                    "An active budget already exists for the specified scope and period.");
        }

        outboxEmitter.enqueueAuditEvent(
                saved.getId(),
                userId,
                "USER",
                "BUDGET_CREATED",
                "BUDGET",
                saved.getId().toString(),
                "SUCCESS",
                Map.of(
                        "periodYm", saved.getPeriodYm().trim(),
                        "currency", saved.getCurrency().trim(),
                        "scope", saved.getCategoryId() == null ? "OVERALL" : "CATEGORY"));

        log.info(
                "Created monthly budget (budgetId={}, userId={}, periodYm={}, currency={})",
                saved.getId(),
                userId,
                saved.getPeriodYm().trim(),
                saved.getCurrency().trim());
        Map<UUID, String> names = categoryName != null ? Map.of(request.categoryId(), categoryName) : Map.of();
        return toDto(saved, names);
    }

    @Transactional
    public BudgetDto updateBudget(
            UUID userId, UUID budgetId, UpdateBudgetRequest request, Long ifMatchVersion) {
        if (request == null || (request.limitAmount() == null && request.rolloverEnabled() == null)) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "At least one of limitAmount or rolloverEnabled must be provided.");
        }
        BudgetEntity entity = budgetRepository
                .findByIdAndUserIdAndDeletedAtIsNull(budgetId, userId)
                .orElseThrow(() -> ExpenseApiErrors.of(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Budget was not found."));

        Long expectedVersion = request.expectedVersion() != null ? request.expectedVersion() : ifMatchVersion;
        if (expectedVersion != null && !expectedVersion.equals(entity.getVersion())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.CONFLICT,
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Budget was modified concurrently; reload and retry.");
        }

        if (Boolean.TRUE.equals(request.rolloverEnabled())) {
            throw ExpenseApiErrors.of(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "BUDGET_ROLLOVER_NOT_APPROVED",
                    "Budget rollover policy is gated pending Product-Owner approval (OQ-33).");
        }

        BigDecimal newLimit = request.limitAmount() != null
                ? parsePositiveLimit(request.limitAmount())
                : entity.getLimitAmount();
        boolean newRollover = request.rolloverEnabled() != null
                ? request.rolloverEnabled()
                : entity.isRolloverEnabled();

        entity.updateLimitAndRollover(newLimit, newRollover, clock.instant());
        BudgetEntity saved = budgetRepository.saveAndFlush(entity);

        outboxEmitter.enqueueAuditEvent(
                saved.getId(),
                userId,
                "USER",
                "BUDGET_UPDATED",
                "BUDGET",
                saved.getId().toString(),
                "SUCCESS",
                Map.of("periodYm", saved.getPeriodYm().trim(), "version", saved.getVersion()));

        return toDto(saved, loadCategoryNameMap(userId));
    }

    @Transactional
    public void deleteBudget(UUID userId, UUID budgetId) {
        BudgetEntity entity = budgetRepository
                .findByIdAndUserIdAndDeletedAtIsNull(budgetId, userId)
                .orElseThrow(() -> ExpenseApiErrors.of(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Budget was not found."));
        entity.softDelete(clock.instant());
        budgetRepository.saveAndFlush(entity);

        outboxEmitter.enqueueAuditEvent(
                entity.getId(),
                userId,
                "USER",
                "BUDGET_DELETED",
                "BUDGET",
                entity.getId().toString(),
                "SUCCESS",
                Map.of("periodYm", entity.getPeriodYm().trim()));
    }

    @Transactional(readOnly = true)
    public BudgetStatusResponse getBudgetStatus(UUID userId, String periodYmRaw) {
        PeriodYm period = parsePeriodYm(periodYmRaw);
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        boolean isPeriodComplete = period.isCompleteAsOf(todayUtc);
        String coverageDisclosure = isPeriodComplete
                ? null
                : "Partial month through " + todayUtc
                        + " (calendar-month basis; fiscal-year reporting rules pending OQ-34).";

        List<BudgetEntity> budgets = budgetRepository.findActiveForUser(userId, period.value());
        Map<UUID, String> categoryNames = loadCategoryNameMap(userId);

        List<CurrencyCategoryAggregate> expenseAggs = transactionRepository.aggregateCategoryBreakdown(
                userId, TransactionType.EXPENSE, period.startDate(), period.endDate(), null);

        Map<String, BigDecimal> totalExpenseByCurrency = new HashMap<>();
        Map<String, Map<UUID, BigDecimal>> categoryExpenseByCurrency = new HashMap<>();
        for (CurrencyCategoryAggregate agg : expenseAggs) {
            String curr = agg.getCurrency().trim();
            BigDecimal sum = agg.getTotalAmount() != null
                    ? agg.getTotalAmount().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP)
                    : ZERO_SCALED;
            totalExpenseByCurrency.merge(curr, sum, BigDecimal::add);
            categoryExpenseByCurrency
                    .computeIfAbsent(curr, k -> new HashMap<>())
                    .merge(agg.getCategoryId(), sum, BigDecimal::add);
        }

        BudgetUtilizationDto overallDto = null;
        List<BudgetUtilizationDto> categoryDtos = new ArrayList<>();

        for (BudgetEntity budget : budgets) {
            String curr = budget.getCurrency().trim();
            BigDecimal spent;
            String catName = null;
            if (budget.getCategoryId() == null) {
                spent = totalExpenseByCurrency.getOrDefault(curr, ZERO_SCALED);
            } else {
                spent = categoryExpenseByCurrency
                        .getOrDefault(curr, Map.of())
                        .getOrDefault(budget.getCategoryId(), ZERO_SCALED);
                catName = categoryNames.getOrDefault(budget.getCategoryId(), "Uncategorized");
            }
            BudgetUtilizationDto dto = computeUtilization(budget, catName, spent);
            if (budget.getCategoryId() == null) {
                overallDto = dto;
            } else {
                categoryDtos.add(dto);
            }
        }

        categoryDtos.sort(Comparator.comparing(
                b -> b.categoryName() != null ? b.categoryName() : "", String.CASE_INSENSITIVE_ORDER));
        return new BudgetStatusResponse(period.value(), isPeriodComplete, coverageDisclosure, overallDto, categoryDtos);
    }

    public static BudgetUtilizationDto computeUtilization(
            BudgetEntity budget, String categoryName, BigDecimal spentRaw) {
        BigDecimal limit = budget.getLimitAmount().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
        BigDecimal spent = spentRaw.setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
        BigDecimal remaining = limit.subtract(spent).setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
        BigDecimal utilizationPct = spent.multiply(HUNDRED).divide(limit, 4, RoundingMode.HALF_UP);
        boolean isOverBudget = spent.compareTo(limit) > 0;

        return new BudgetUtilizationDto(
                budget.getId(),
                budget.getCategoryId(),
                categoryName,
                budget.getPeriodYm().trim(),
                budget.getCurrency().trim(),
                limit.toPlainString(),
                spent.toPlainString(),
                remaining.toPlainString(),
                utilizationPct.toPlainString(),
                isOverBudget);
    }

    public static PeriodYm parsePeriodYm(String raw) {
        if (raw == null || raw.isBlank()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "periodYm is required and must match YYYY-MM.");
        }
        try {
            return new PeriodYm(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "periodYm must match YYYY-MM.");
        }
    }

    private Map<UUID, String> loadCategoryNameMap(UUID userId) {
        Map<UUID, String> names = new HashMap<>();
        for (CategoryEntity cat : categoryRepository.findVisibleForUser(userId, null, true)) {
            names.put(cat.getId(), cat.getName());
        }
        return names;
    }

    private static BudgetDto toDto(BudgetEntity entity, Map<UUID, String> categoryNames) {
        String catName = entity.getCategoryId() != null
                ? categoryNames.getOrDefault(entity.getCategoryId(), "Uncategorized")
                : null;
        return new BudgetDto(
                entity.getId(),
                entity.getCategoryId(),
                catName,
                entity.getPeriodYm().trim(),
                entity.getLimitAmount().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP).toPlainString(),
                entity.getCurrency().trim(),
                entity.isRolloverEnabled(),
                entity.getVersion());
    }

    private static BigDecimal parsePositiveLimit(String raw) {
        if (raw == null || !POSITIVE_DECIMAL.matcher(raw.trim()).matches()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "limitAmount must be a strictly positive decimal string with up to 4 decimal places.");
        }
        BigDecimal bd = new BigDecimal(raw.trim()).setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
        if (bd.compareTo(BigDecimal.ZERO) <= 0) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "limitAmount must be strictly greater than zero.");
        }
        return bd;
    }

    private static String normalizeCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return Money.DEFAULT_CURRENCY;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY_PATTERN.matcher(upper).matches()) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "UNSUPPORTED_CURRENCY",
                    "currency must be a 3-letter uppercase ISO 4217 code.");
        }
        return upper;
    }

    private static boolean matchesCreateRequest(
            BudgetEntity prior, UUID categoryId, String periodYm, BigDecimal limitAmount, String currency) {
        return Objects.equals(prior.getCategoryId(), categoryId)
                && prior.getPeriodYm().trim().equals(periodYm)
                && prior.getLimitAmount().compareTo(limitAmount) == 0
                && prior.getCurrency().trim().equals(currency);
    }
}
