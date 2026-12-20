package com.finmind.expense.application;

import com.finmind.common.finance.FinancialWireModels.CalculationDisclosure;
import com.finmind.common.finance.FinancialWireModels.DataAvailabilityStatus;
import com.finmind.common.finance.Money;
import com.finmind.common.finance.PeriodYm;
import com.finmind.expense.api.BudgetSummaryDtos.*;
import com.finmind.expense.api.ExpenseDtos;
import com.finmind.expense.api.ExpenseDtos.TransactionListResponse;
import com.finmind.expense.domain.CategoryEntity;
import com.finmind.expense.domain.ExpenseApiErrors;
import com.finmind.expense.domain.TransactionType;
import com.finmind.expense.repository.CategoryRepository;
import com.finmind.expense.repository.TransactionRepository;
import com.finmind.expense.repository.TransactionRepository.CurrencyCategoryAggregate;
import com.finmind.expense.repository.TransactionRepository.CurrencyTypeAggregate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deterministic 5-type cash-flow summary, category breakdown, and bounded internal retrieval (EXP-08, EXP-10, DEC-13).
 * Never silently nets REFUND/TRANSFER/INVESTMENT_CONTRIBUTION into netCashFlow while OQ-26 is pending;
 * never sums across currencies while OQ-12/OQ-28 remain gated.
 */
@Service
public class ExpenseSummaryService {

    public static final String CASHFLOW_FORMULA_VERSION = "CASHFLOW_INCOME_MINUS_EXPENSE_V1";
    public static final String FORMULA_STATUS_PROVISIONAL = "PROVISIONAL_PENDING_PO_APPROVAL";

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal ZERO_SCALED = BigDecimal.ZERO.setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
    private static final Pattern CURRENCY_PATTERN = Pattern.compile(ExpenseDtos.CURRENCY_REGEX);
    private static final long MAX_RANGE_DAYS = 3660L;

    private final TransactionRepository transactionRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionService transactionService;
    private final Clock clock;

    public ExpenseSummaryService(
            TransactionRepository transactionRepository,
            CategoryRepository categoryRepository,
            TransactionService transactionService,
            Clock clock) {
        this.transactionRepository = transactionRepository;
        this.categoryRepository = categoryRepository;
        this.transactionService = transactionService;
        this.clock = clock;
    }

    public record ResolvedDateRange(
            LocalDate startDate, LocalDate endDate, boolean isPeriodComplete, String coverageDisclosure) {}

    public ResolvedDateRange resolvePublicRange(String periodYmRaw, LocalDate fromDate, LocalDate toDate) {
        boolean hasPeriodYm = periodYmRaw != null && !periodYmRaw.isBlank();
        boolean hasExplicitDates = fromDate != null || toDate != null;
        if (hasPeriodYm && hasExplicitDates) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Specify either periodYm or (fromDate and toDate), not both.");
        }
        if (hasPeriodYm) {
            PeriodYm period = BudgetService.parsePeriodYm(periodYmRaw);
            return buildRange(period.startDate(), period.endDate());
        }
        if (fromDate == null || toDate == null) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Either periodYm or both fromDate and toDate are required.");
        }
        return resolveExplicitRange(fromDate, toDate);
    }

    public ResolvedDateRange resolveExplicitRange(LocalDate fromDate, LocalDate toDate) {
        if (fromDate == null || toDate == null) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Both fromDate and toDate are required.");
        }
        if (fromDate.isAfter(toDate)) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "fromDate must be on or before toDate.");
        }
        if (ChronoUnit.DAYS.between(fromDate, toDate) > MAX_RANGE_DAYS) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DATE_RANGE",
                    "Requested date range must not exceed 10 years.");
        }
        return buildRange(fromDate, toDate);
    }

    private ResolvedDateRange buildRange(LocalDate start, LocalDate end) {
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        boolean complete = todayUtc.isAfter(end);
        String disclosure = null;
        if (!complete) {
            LocalDate effectiveThrough = todayUtc.isBefore(start) ? start : todayUtc;
            disclosure = "Partial period through " + effectiveThrough
                    + " (calendar-period basis; fiscal-year reporting rules pending OQ-34).";
        }
        return new ResolvedDateRange(start, end, complete, disclosure);
    }

    @Transactional(readOnly = true)
    public ExpensePeriodSummaryResponse computePeriodSummary(UUID userId, ResolvedDateRange range) {
        List<CurrencyTypeAggregate> aggregates =
                transactionRepository.aggregatePeriodByCurrencyAndType(userId, range.startDate(), range.endDate());

        Map<String, EnumMap<TransactionType, BigDecimal>> totalsByCurrency = new HashMap<>();
        Map<String, Integer> countsByCurrency = new HashMap<>();

        for (CurrencyTypeAggregate agg : aggregates) {
            String curr = agg.getCurrency().trim();
            BigDecimal sum = agg.getTotalAmount() != null
                    ? agg.getTotalAmount().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP)
                    : ZERO_SCALED;
            totalsByCurrency
                    .computeIfAbsent(curr, k -> new EnumMap<>(TransactionType.class))
                    .merge(agg.getTxType(), sum, BigDecimal::add);
            countsByCurrency.merge(curr, Math.toIntExact(agg.getTxCount()), Integer::sum);
        }

        List<String> sortedCurrencies = sortCurrencies(totalsByCurrency.keySet());
        List<CurrencySummaryBreakdown> breakdowns = new ArrayList<>(sortedCurrencies.size());

        for (String curr : sortedCurrencies) {
            EnumMap<TransactionType, BigDecimal> map = totalsByCurrency.get(curr);
            BigDecimal income = map.getOrDefault(TransactionType.INCOME, ZERO_SCALED);
            BigDecimal expenses = map.getOrDefault(TransactionType.EXPENSE, ZERO_SCALED);
            BigDecimal refunds = map.getOrDefault(TransactionType.REFUND, ZERO_SCALED);
            BigDecimal transfers = map.getOrDefault(TransactionType.TRANSFER, ZERO_SCALED);
            BigDecimal investments = map.getOrDefault(TransactionType.INVESTMENT_CONTRIBUTION, ZERO_SCALED);
            BigDecimal netCashFlow = income.subtract(expenses).setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);

            breakdowns.add(new CurrencySummaryBreakdown(
                    curr,
                    income.toPlainString(),
                    expenses.toPlainString(),
                    refunds.toPlainString(),
                    transfers.toPlainString(),
                    investments.toPlainString(),
                    netCashFlow.toPlainString(),
                    countsByCurrency.getOrDefault(curr, 0)));
        }

        DataAvailabilityStatus status =
                breakdowns.isEmpty() ? DataAvailabilityStatus.EMPTY : DataAvailabilityStatus.AVAILABLE;

        CalculationDisclosure calcDisclosure = new CalculationDisclosure(
                CASHFLOW_FORMULA_VERSION,
                FORMULA_STATUS_PROVISIONAL,
                List.of("INCOME", "EXPENSE"),
                List.of("REFUND", "TRANSFER", "INVESTMENT_CONTRIBUTION"),
                "OQ-26",
                range.isPeriodComplete(),
                range.coverageDisclosure());

        return new ExpensePeriodSummaryResponse(
                status,
                range.startDate(),
                range.endDate(),
                range.isPeriodComplete(),
                range.coverageDisclosure(),
                breakdowns,
                calcDisclosure);
    }

    @Transactional(readOnly = true)
    public ExpenseBreakdownResponse computeCategoryBreakdown(
            UUID userId, ResolvedDateRange range, String txTypeRaw, String currencyRaw) {
        TransactionType txType = parseBreakdownTxType(txTypeRaw);
        String normalizedCurrency = normalizeOptionalCurrency(currencyRaw);

        List<CurrencyCategoryAggregate> aggregates = transactionRepository.aggregateCategoryBreakdown(
                userId, txType, range.startDate(), range.endDate(), normalizedCurrency);

        Map<UUID, String> categoryNames = new HashMap<>();
        for (CategoryEntity cat : categoryRepository.findVisibleForUser(userId, null, true)) {
            categoryNames.put(cat.getId(), cat.getName());
        }

        Map<String, List<CurrencyCategoryAggregate>> rowsByCurrency = new HashMap<>();
        for (CurrencyCategoryAggregate agg : aggregates) {
            rowsByCurrency.computeIfAbsent(agg.getCurrency().trim(), k -> new ArrayList<>()).add(agg);
        }

        List<String> sortedCurrencies = sortCurrencies(rowsByCurrency.keySet());
        List<CurrencyBreakdownGroup> groups = new ArrayList<>(sortedCurrencies.size());

        for (String curr : sortedCurrencies) {
            List<CurrencyCategoryAggregate> catRows = rowsByCurrency.get(curr);
            BigDecimal totalForCurrency = ZERO_SCALED;
            for (CurrencyCategoryAggregate row : catRows) {
                if (row.getTotalAmount() != null) {
                    totalForCurrency = totalForCurrency.add(
                            row.getTotalAmount().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP));
                }
            }
            BigDecimal finalTotal = totalForCurrency.setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);

            List<CategoryBreakdownItem> items = new ArrayList<>(catRows.size());
            for (CurrencyCategoryAggregate row : catRows) {
                BigDecimal amount = row.getTotalAmount() != null
                        ? row.getTotalAmount().setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP)
                        : ZERO_SCALED;
                String sharePct = finalTotal.compareTo(BigDecimal.ZERO) > 0
                        ? amount.multiply(HUNDRED).divide(finalTotal, 4, RoundingMode.HALF_UP).toPlainString()
                        : null;
                String catName = categoryNames.getOrDefault(row.getCategoryId(), "Uncategorized");
                items.add(new CategoryBreakdownItem(
                        row.getCategoryId(),
                        catName,
                        amount.toPlainString(),
                        sharePct,
                        Math.toIntExact(row.getTxCount())));
            }

            items.sort(Comparator.comparing((CategoryBreakdownItem i) -> new BigDecimal(i.amount()))
                    .reversed()
                    .thenComparing(CategoryBreakdownItem::categoryName, String.CASE_INSENSITIVE_ORDER));

            groups.add(new CurrencyBreakdownGroup(curr, finalTotal.toPlainString(), items));
        }

        DataAvailabilityStatus status =
                groups.isEmpty() ? DataAvailabilityStatus.EMPTY : DataAvailabilityStatus.AVAILABLE;

        return new ExpenseBreakdownResponse(
                status,
                range.startDate(),
                range.endDate(),
                range.isPeriodComplete(),
                range.coverageDisclosure(),
                txType,
                groups);
    }

    @Transactional(readOnly = true)
    public InternalBoundedTransactionsResponse listBoundedTransactions(
            UUID userId,
            LocalDate fromDate,
            LocalDate toDate,
            UUID categoryId,
            TransactionType txType,
            String queryText,
            Integer limitParam) {
        resolveExplicitRange(fromDate, toDate);
        if (queryText != null && queryText.length() > 80) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Search query q must be at most 80 characters.");
        }
        int limit = limitParam == null ? 15 : limitParam;
        if (limit < 1 || limit > 50) {
            throw ExpenseApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Internal limit must be between 1 and 50.");
        }
        TransactionListResponse page = transactionService.listTransactions(
                userId, fromDate, toDate, categoryId, txType, null, null, queryText, "transactionDate:desc", limit, null);
        return new InternalBoundedTransactionsResponse(page.items(), page.page().hasMore());
    }

    private static TransactionType parseBreakdownTxType(String raw) {
        if (raw == null || raw.isBlank()) {
            return TransactionType.EXPENSE;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("EXPENSE".equals(upper)) {
            return TransactionType.EXPENSE;
        }
        if ("INCOME".equals(upper)) {
            return TransactionType.INCOME;
        }
        throw ExpenseApiErrors.of(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                "txType for category breakdown must be EXPENSE or INCOME.");
    }

    private static String normalizeOptionalCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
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

    private static List<String> sortCurrencies( Iterable<String> currencies ) {
        List<String> list = new ArrayList<>();
        for (String c : currencies) {
            list.add(c);
        }
        list.sort((a, b) -> {
            if (Money.DEFAULT_CURRENCY.equals(a) && !Money.DEFAULT_CURRENCY.equals(b)) {
                return -1;
            }
            if (!Money.DEFAULT_CURRENCY.equals(a) && Money.DEFAULT_CURRENCY.equals(b)) {
                return 1;
            }
            return a.compareTo(b);
        });
        return list;
    }
}
