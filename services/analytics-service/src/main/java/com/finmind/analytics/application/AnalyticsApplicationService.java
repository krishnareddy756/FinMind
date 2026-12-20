package com.finmind.analytics.application;

import com.finmind.analytics.api.AnalyticsDtos.*;
import com.finmind.analytics.cache.AnalyticsRedisCacheService;
import com.finmind.analytics.client.ExpenseInternalClient;
import com.finmind.analytics.client.ExpenseInternalClient.UpstreamFetchResult;
import com.finmind.analytics.config.AnalyticsPolicyProperties;
import com.finmind.analytics.domain.AnalyticsApiErrors;
import com.finmind.analytics.domain.CalculationRunEntity;
import com.finmind.analytics.domain.DashboardProjectionEntity;
import com.finmind.analytics.domain.FxRateSnapshotEntity;
import com.finmind.analytics.domain.PeriodFinancialSummaryEntity;
import com.finmind.analytics.messaging.AnalyticsOutboxEmitter;
import com.finmind.analytics.repository.CalculationRunRepository;
import com.finmind.analytics.repository.DashboardProjectionRepository;
import com.finmind.analytics.repository.FxRateSnapshotRepository;
import com.finmind.analytics.repository.PeriodFinancialSummaryRepository;
import com.finmind.common.finance.FinancialWireModels.*;
import com.finmind.common.finance.Money;
import com.finmind.common.finance.PeriodYm;
import com.github.f4b6a3.uuid.UuidCreator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Deterministic Analytics and Dashboard orchestration service (DASH-01..08, EXP-10, AI-11, BR-05, BR-09, BR-15).
 * Keeps unapproved OQ-26 savings rate, OQ-12/OQ-28 FX consolidation, M6 portfolio, and OQ-37 net worth explicitly gated.
 */
@Service
public class AnalyticsApplicationService {

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final Set<String> VALID_GRANULARITIES = Set.of("MONTHLY", "WEEKLY");
    private static final Set<String> VALID_ALLOCATION_GROUPS = Set.of("ASSET_CLASS", "INSTRUMENT", "SECTOR");
    private static final long MAX_TREND_DAYS = 740L;
    private static final long MAX_QUERY_DAYS = 3660L;

    public record DateWindow(
            String periodKey,
            LocalDate startDate,
            LocalDate endDate,
            boolean isPeriodComplete,
            String coverageDisclosure) {}

    private final ExpenseInternalClient expenseClient;
    private final AnalyticsRedisCacheService redisCache;
    private final DashboardProjectionRepository projectionRepository;
    private final PeriodFinancialSummaryRepository summaryRepository;
    private final FxRateSnapshotRepository fxRateRepository;
    private final CalculationRunRepository calculationRunRepository;
    private final AnalyticsPolicyProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AnalyticsApplicationService(
            ExpenseInternalClient expenseClient,
            AnalyticsRedisCacheService redisCache,
            DashboardProjectionRepository projectionRepository,
            PeriodFinancialSummaryRepository summaryRepository,
            FxRateSnapshotRepository fxRateRepository,
            CalculationRunRepository calculationRunRepository,
            AnalyticsPolicyProperties properties,
            JsonMapper jsonMapper,
            Clock clock) {
        this.expenseClient = expenseClient;
        this.redisCache = redisCache;
        this.projectionRepository = projectionRepository;
        this.summaryRepository = summaryRepository;
        this.fxRateRepository = fxRateRepository;
        this.calculationRunRepository = calculationRunRepository;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    public DateWindow resolveDashboardWindow(String periodYmRaw, LocalDate fromDate, LocalDate toDate) {
        boolean hasPeriodYm = periodYmRaw != null && !periodYmRaw.isBlank();
        boolean hasDates = fromDate != null || toDate != null;
        if (hasPeriodYm && hasDates) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Specify either periodYm or (fromDate and toDate), not both.");
        }
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        if (hasPeriodYm) {
            PeriodYm period = parsePeriodYm(periodYmRaw, "periodYm");
            PeriodWindowMeta meta = DeterministicFinanceCalculator.buildPeriodWindowMeta(period, todayUtc);
            return new DateWindow(
                    period.value(), meta.periodStart(), meta.periodEnd(), meta.isPeriodComplete(), meta.coverageDisclosure());
        }
        if (hasDates) {
            return resolveExplicitWindow(fromDate, toDate);
        }
        PeriodYm currentMonth = PeriodYm.of(YearMonth.from(todayUtc));
        PeriodWindowMeta meta = DeterministicFinanceCalculator.buildPeriodWindowMeta(currentMonth, todayUtc);
        return new DateWindow(
                currentMonth.value(), meta.periodStart(), meta.periodEnd(), meta.isPeriodComplete(), meta.coverageDisclosure());
    }

    public DateWindow resolveExplicitWindow(LocalDate fromDate, LocalDate toDate) {
        if (fromDate == null || toDate == null) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Both fromDate and toDate are required.");
        }
        if (fromDate.isAfter(toDate)) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "fromDate must be on or before toDate.");
        }
        if (ChronoUnit.DAYS.between(fromDate, toDate) > MAX_QUERY_DAYS) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Date range must not exceed 10 years.");
        }
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        boolean complete = todayUtc.isAfter(toDate);
        String disclosure = null;
        if (!complete) {
            LocalDate through = todayUtc.isBefore(fromDate) ? fromDate : todayUtc;
            disclosure = "Partial period through " + through
                    + " (calendar-period basis; fiscal-year reporting rules pending OQ-34).";
        }
        return new DateWindow(fromDate + "_" + toDate, fromDate, toDate, complete, disclosure);
    }

    @Transactional
    public CashFlowWidgetResponse getCashFlow(
            UUID userId, String bearerToken, DateWindow window, String reportingCurrencyRaw) {
        String reportingCurrency = normalizeCurrency(reportingCurrencyRaw);
        Optional<CashFlowWidgetResponse> cached = redisCache.getDashboardEntry(
                userId, "cashflow", window.periodKey(), reportingCurrency, CashFlowWidgetResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        Instant now = clock.instant();
        UpstreamFetchResult<UpstreamPeriodSummary> upstream =
                expenseClient.fetchPeriodSummary(bearerToken, window.startDate(), window.endDate());
        if (!upstream.available()) {
            FreshnessMetadata unavailableFreshness = new FreshnessMetadata(
                    "expense-service",
                    DataAvailabilityStatus.UNAVAILABLE,
                    false,
                    null,
                    now,
                    null,
                    DelayClass.NOT_APPLICABLE,
                    upstream.failureMessage());
            return new CashFlowWidgetResponse(
                    null,
                    DataAvailabilityStatus.UNAVAILABLE,
                    window.startDate(),
                    window.endDate(),
                    window.isPeriodComplete(),
                    window.coverageDisclosure(),
                    reportingCurrency,
                    new FxConversionMetadata(FxStatus.SINGLE_CURRENCY_NO_FX_NEEDED, reportingCurrency, List.of(), null),
                    List.of(),
                    unavailableFreshness);
        }

        UpstreamPeriodSummary data = upstream.payload();
        List<CurrencyCashFlowTotals> totals =
                data.currencyBreakdowns() != null ? data.currencyBreakdowns() : List.of();
        List<String> currencies = totals.stream().map(CurrencyCashFlowTotals::currency).toList();
        FxConversionMetadata fxMeta = DeterministicFinanceCalculator.buildFxMetadata(reportingCurrency, currencies);

        persistPeriodSummaries(userId, window, totals, now);

        DataAvailabilityStatus status =
                totals.isEmpty() ? DataAvailabilityStatus.EMPTY : DataAvailabilityStatus.AVAILABLE;
        FreshnessMetadata freshness = new FreshnessMetadata(
                "expense-service", status, false, now, now, null, DelayClass.NOT_APPLICABLE, null);

        CashFlowWidgetResponse response = new CashFlowWidgetResponse(
                null,
                status,
                window.startDate(),
                window.endDate(),
                data.isPeriodComplete(),
                data.coverageDisclosure(),
                reportingCurrency,
                fxMeta,
                totals,
                freshness);
        redisCache.putDashboardEntry(userId, "cashflow", window.periodKey(), reportingCurrency, response);
        return response;
    }

    @Transactional(readOnly = true)
    public SavingsWidgetResponse getSavings(UUID userId, DateWindow window, String reportingCurrencyRaw) {
        String reportingCurrency = normalizeCurrency(reportingCurrencyRaw);
        Instant now = clock.instant();

        // Strictly gated under OQ-26 until Product Owner approves savings-rate formula
        String disclosureMsg =
                "Savings-rate calculation is gated pending Product-Owner approval of OQ-26 (treatment of REFUND, TRANSFER, and INVESTMENT_CONTRIBUTION).";
        CalculationDisclosure calcDisclosure = new CalculationDisclosure(
                DeterministicFinanceCalculator.FORMULA_SAVINGS_GATED_OQ26,
                "PROVISIONAL_PENDING_PO_APPROVAL",
                List.of(),
                List.of("INCOME", "EXPENSE", "REFUND", "TRANSFER", "INVESTMENT_CONTRIBUTION"),
                "OQ-26",
                window.isPeriodComplete(),
                disclosureMsg);

        FreshnessMetadata freshness = new FreshnessMetadata(
                "analytics-service",
                DataAvailabilityStatus.UNAVAILABLE,
                false,
                null,
                now,
                null,
                DelayClass.NOT_APPLICABLE,
                disclosureMsg);

        return new SavingsWidgetResponse(
                null,
                DataAvailabilityStatus.UNAVAILABLE,
                window.startDate(),
                window.endDate(),
                reportingCurrency,
                List.of(),
                calcDisclosure,
                new FxConversionMetadata(FxStatus.SINGLE_CURRENCY_NO_FX_NEEDED, reportingCurrency, List.of(), null),
                freshness);
    }

    @Transactional(readOnly = true)
    public NetWorthResponse getNetWorth(UUID userId, String reportingCurrencyRaw) {
        String reportingCurrency = normalizeCurrency(reportingCurrencyRaw);
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        return new NetWorthResponse(
                null,
                DataAvailabilityStatus.UNAVAILABLE,
                todayUtc,
                reportingCurrency,
                "PARTIAL",
                List.of("PORTFOLIO_HOLDINGS", "LIABILITIES", "NON_CONNECTED_ASSETS"),
                null,
                null,
                null,
                List.of(),
                new FxConversionMetadata(FxStatus.SINGLE_CURRENCY_NO_FX_NEEDED, reportingCurrency, List.of(), null),
                "Net worth is partial/unavailable: portfolio provider integration (M6) and liability capture rules (OQ-37) are not connected; unavailable totals remain null rather than zero (BR-05, AC-13).");
    }

    @Transactional(readOnly = true)
    public AllocationWidgetResponse getAllocation(UUID userId, String groupByRaw, String reportingCurrencyRaw) {
        String groupBy = (groupByRaw == null || groupByRaw.isBlank())
                ? "ASSET_CLASS"
                : groupByRaw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ALLOCATION_GROUPS.contains(groupBy)) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "groupBy must be one of ASSET_CLASS, INSTRUMENT, or SECTOR.");
        }
        String reportingCurrency = normalizeCurrency(reportingCurrencyRaw);
        Instant now = clock.instant();
        FreshnessMetadata freshness = new FreshnessMetadata(
                "portfolio-service",
                DataAvailabilityStatus.UNAVAILABLE,
                false,
                null,
                now,
                null,
                DelayClass.NOT_APPLICABLE,
                "Portfolio provider integration is not connected in M5 (gated pending M6 / INDmoney approval).");

        return new AllocationWidgetResponse(
                null,
                DataAvailabilityStatus.UNAVAILABLE,
                groupBy,
                reportingCurrency,
                new FxConversionMetadata(FxStatus.SINGLE_CURRENCY_NO_FX_NEEDED, reportingCurrency, List.of(), null),
                null,
                List.of(),
                freshness);
    }

    @Transactional
    public DashboardOverviewResponse getDashboardOverview(
            UUID userId, String bearerToken, DateWindow window, String reportingCurrencyRaw) {
        String reportingCurrency = normalizeCurrency(reportingCurrencyRaw);
        Optional<DashboardOverviewResponse> cached = redisCache.getDashboardEntry(
                userId, "overview", window.periodKey(), reportingCurrency, DashboardOverviewResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        Instant now = clock.instant();
        CashFlowWidgetResponse cashFlow = getCashFlow(userId, bearerToken, window, reportingCurrency);
        SavingsWidgetResponse savings = getSavings(userId, window, reportingCurrency);
        NetWorthResponse netWorth = getNetWorth(userId, reportingCurrency);

        FreshnessMetadata portfolioFreshness = new FreshnessMetadata(
                "portfolio-service",
                DataAvailabilityStatus.UNAVAILABLE,
                false,
                null,
                now,
                null,
                DelayClass.NOT_APPLICABLE,
                "Portfolio integration is gated pending M6.");
        PortfolioHeadlineWidget portfolioWidget = new PortfolioHeadlineWidget(
                DataAvailabilityStatus.UNAVAILABLE, null, null, null, null, null, List.of(), portfolioFreshness);

        List<String> failedSources = new ArrayList<>();
        if (cashFlow.dataStatus() == DataAvailabilityStatus.UNAVAILABLE) {
            failedSources.add("expenses");
        }

        DataAvailabilityStatus overallStatus = cashFlow.dataStatus() == DataAvailabilityStatus.UNAVAILABLE
                ? DataAvailabilityStatus.UNAVAILABLE
                : DataAvailabilityStatus.PARTIAL;

        DashboardOverviewResponse overview = new DashboardOverviewResponse(
                overallStatus,
                true,
                window.startDate(),
                window.endDate(),
                reportingCurrency,
                window.isPeriodComplete(),
                window.coverageDisclosure(),
                cashFlow,
                savings,
                portfolioWidget,
                netWorth,
                cashFlow.fxConversion(),
                List.of(cashFlow.freshness(), portfolioFreshness),
                failedSources);

        if (cashFlow.dataStatus() != DataAvailabilityStatus.UNAVAILABLE) {
            upsertDashboardProjection(userId, window.periodKey(), reportingCurrency, cashFlow.dataStatus(), overview, now);
            redisCache.putDashboardEntry(userId, "overview", window.periodKey(), reportingCurrency, overview);
        }
        return overview;
    }

    public TrendsResponse getTrends(
            UUID userId,
            String bearerToken,
            LocalDate fromDate,
            LocalDate toDate,
            String granularityRaw,
            String reportingCurrencyRaw) {
        if (fromDate == null || toDate == null) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Both fromDate and toDate are required.");
        }
        if (fromDate.isAfter(toDate)) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "fromDate must be on or before toDate.");
        }
        long spanDays = ChronoUnit.DAYS.between(fromDate, toDate);
        long monthCount = ChronoUnit.MONTHS.between(YearMonth.from(fromDate), YearMonth.from(toDate)) + 1;
        if (spanDays > MAX_TREND_DAYS || monthCount > 24) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Trends window must not exceed 24 months.");
        }

        String granularity = (granularityRaw == null || granularityRaw.isBlank())
                ? "MONTHLY"
                : granularityRaw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_GRANULARITIES.contains(granularity)) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "granularity must be MONTHLY or WEEKLY.");
        }
        String reportingCurrency = normalizeCurrency(reportingCurrencyRaw);
        String cachePeriodKey = fromDate + "_" + toDate + "_" + granularity;

        Optional<TrendsResponse> cached =
                redisCache.getDashboardEntry(userId, "trends", cachePeriodKey, reportingCurrency, TrendsResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        Instant now = clock.instant();
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        List<BucketSlice> slices = buildTrendSlices(fromDate, toDate, granularity);

        List<CashFlowTrendPoint> points = new ArrayList<>();
        Set<String> observedCurrencies = new LinkedHashSet<>();

        for (BucketSlice slice : slices) {
            UpstreamFetchResult<UpstreamPeriodSummary> res =
                    expenseClient.fetchPeriodSummary(bearerToken, slice.start(), slice.end());
            if (!res.available()) {
                FreshnessMetadata unavailableFreshness = new FreshnessMetadata(
                        "expense-service",
                        DataAvailabilityStatus.UNAVAILABLE,
                        false,
                        null,
                        now,
                        null,
                        DelayClass.NOT_APPLICABLE,
                        res.failureMessage());
                return new TrendsResponse(
                        DataAvailabilityStatus.UNAVAILABLE,
                        fromDate,
                        toDate,
                        granularity,
                        reportingCurrency,
                        List.of(),
                        new PortfolioTrendSeries(DataAvailabilityStatus.UNAVAILABLE, List.of()),
                        new FxConversionMetadata(FxStatus.SINGLE_CURRENCY_NO_FX_NEEDED, reportingCurrency, List.of(), null),
                        unavailableFreshness);
            }

            List<CurrencyCashFlowTotals> breakdowns = res.payload().currencyBreakdowns();
            boolean bucketComplete = todayUtc.isAfter(slice.end());
            if (breakdowns == null || breakdowns.isEmpty()) {
                points.add(new CashFlowTrendPoint(
                        slice.key(),
                        slice.start(),
                        slice.end(),
                        bucketComplete,
                        reportingCurrency,
                        "0.0000",
                        "0.0000",
                        "0.0000"));
            } else {
                for (CurrencyCashFlowTotals b : breakdowns) {
                    observedCurrencies.add(b.currency().trim());
                    points.add(new CashFlowTrendPoint(
                            slice.key(),
                            slice.start(),
                            slice.end(),
                            bucketComplete,
                            b.currency().trim(),
                            b.totalIncome(),
                            b.totalExpenses(),
                            b.netCashFlow()));
                }
            }
        }

        DataAvailabilityStatus status =
                observedCurrencies.isEmpty() ? DataAvailabilityStatus.EMPTY : DataAvailabilityStatus.AVAILABLE;
        FxConversionMetadata fxMeta =
                DeterministicFinanceCalculator.buildFxMetadata(reportingCurrency, observedCurrencies);
        FreshnessMetadata freshness = new FreshnessMetadata(
                "expense-service", status, false, now, now, null, DelayClass.NOT_APPLICABLE, null);

        TrendsResponse response = new TrendsResponse(
                status,
                fromDate,
                toDate,
                granularity,
                reportingCurrency,
                points,
                new PortfolioTrendSeries(DataAvailabilityStatus.UNAVAILABLE, List.of()),
                fxMeta,
                freshness);
        redisCache.putDashboardEntry(userId, "trends", cachePeriodKey, reportingCurrency, response);
        return response;
    }

    public SpendingComparisonResponse getSpendingComparison(
            UUID userId,
            String bearerToken,
            String currentPeriodYmRaw,
            String baselinePeriodYmRaw,
            String currencyFilterRaw) {
        PeriodYm currentPeriod = parsePeriodYm(currentPeriodYmRaw, "currentPeriodYm");
        PeriodYm baselinePeriod = (baselinePeriodYmRaw != null && !baselinePeriodYmRaw.isBlank())
                ? parsePeriodYm(baselinePeriodYmRaw, "baselinePeriodYm")
                : PeriodYm.of(currentPeriod.toYearMonth().minusMonths(1));

        if (currentPeriod.value().equals(baselinePeriod.value())) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "currentPeriodYm and baselinePeriodYm must be distinct periods.");
        }
        String normalizedCurrencyFilter = normalizeOptionalCurrency(currencyFilterRaw);
        String cacheCurrencyKey = normalizedCurrencyFilter != null ? normalizedCurrencyFilter : "ALL";
        String cachePeriodKey = currentPeriod.value() + "_vs_" + baselinePeriod.value();

        Optional<SpendingComparisonResponse> cached = redisCache.getDashboardEntry(
                userId, "comparison", cachePeriodKey, cacheCurrencyKey, SpendingComparisonResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        Instant now = clock.instant();
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        PeriodWindowMeta curMeta = DeterministicFinanceCalculator.buildPeriodWindowMeta(currentPeriod, todayUtc);
        PeriodWindowMeta baseMeta = DeterministicFinanceCalculator.buildPeriodWindowMeta(baselinePeriod, todayUtc);

        UpstreamFetchResult<UpstreamExpenseBreakdown> curRes = expenseClient.fetchCategoryBreakdown(
                bearerToken, curMeta.periodStart(), curMeta.periodEnd(), "EXPENSE", normalizedCurrencyFilter);
        UpstreamFetchResult<UpstreamExpenseBreakdown> baseRes = expenseClient.fetchCategoryBreakdown(
                bearerToken, baseMeta.periodStart(), baseMeta.periodEnd(), "EXPENSE", normalizedCurrencyFilter);

        boolean bothComplete = curMeta.isPeriodComplete() && baseMeta.isPeriodComplete();
        String combinedDisclosure = buildCombinedCoverageDisclosure(curMeta, baseMeta);

        CalculationDisclosure calcDisclosure = new CalculationDisclosure(
                DeterministicFinanceCalculator.FORMULA_MOM_EXPENSE_V1,
                "APPROVED_DETERMINISTIC",
                List.of("EXPENSE"),
                List.of("INCOME", "REFUND", "TRANSFER", "INVESTMENT_CONTRIBUTION"),
                bothComplete ? null : "OQ-34",
                bothComplete,
                combinedDisclosure);

        if (!curRes.available() || !baseRes.available()) {
            String msg = !curRes.available() ? curRes.failureMessage() : baseRes.failureMessage();
            FreshnessMetadata unavailable = new FreshnessMetadata(
                    "expense-service",
                    DataAvailabilityStatus.UNAVAILABLE,
                    false,
                    null,
                    now,
                    null,
                    DelayClass.NOT_APPLICABLE,
                    msg);
            return new SpendingComparisonResponse(
                    null,
                    DataAvailabilityStatus.UNAVAILABLE,
                    curMeta,
                    baseMeta,
                    List.of(),
                    calcDisclosure,
                    unavailable);
        }

        List<CurrencySpendingComparisonDto> comparisons = DeterministicFinanceCalculator.computeSpendingComparisons(
                curRes.payload().currencyGroups(), baseRes.payload().currencyGroups());

        DataAvailabilityStatus status =
                comparisons.isEmpty() ? DataAvailabilityStatus.EMPTY : DataAvailabilityStatus.AVAILABLE;
        FreshnessMetadata freshness = new FreshnessMetadata(
                "expense-service", status, false, now, now, null, DelayClass.NOT_APPLICABLE, null);

        SpendingComparisonResponse response = new SpendingComparisonResponse(
                null, status, curMeta, baseMeta, comparisons, calcDisclosure, freshness);
        redisCache.putDashboardEntry(userId, "comparison", cachePeriodKey, cacheCurrencyKey, response);
        return response;
    }

    @Transactional(readOnly = true)
    public FxRateLookupResponse lookupFxRate(String baseCurrencyRaw, String quoteCurrencyRaw) {
        if (baseCurrencyRaw == null || baseCurrencyRaw.isBlank() || quoteCurrencyRaw == null || quoteCurrencyRaw.isBlank()) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "Both baseCurrency and quoteCurrency are required.");
        }
        String base = normalizeCurrency(baseCurrencyRaw);
        String quote = normalizeCurrency(quoteCurrencyRaw);
        if (base.equals(quote)) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "baseCurrency and quoteCurrency must be distinct ISO 4217 codes.");
        }

        Optional<FxRateLookupResponse> cached = redisCache.getFxRate(base, quote, FxRateLookupResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        if (properties.getGates().isFxProviderEnabled()) {
            Optional<FxRateSnapshotEntity> snapOpt =
                    fxRateRepository.findFirstByBaseCurrencyAndQuoteCurrencyOrderByEffectiveAtDesc(base, quote);
            if (snapOpt.isPresent()) {
                FxRateSnapshotEntity snap = snapOpt.get();
                FxRateLookupResponse found = new FxRateLookupResponse(
                        "CONVERTED",
                        base,
                        quote,
                        snap.getExchangeRate().setScale(8, RoundingMode.HALF_UP).toPlainString(),
                        snap.getRateSource(),
                        snap.getEffectiveAt(),
                        snap.getRetrievedAt(),
                        null);
                redisCache.putFxRate(base, quote, found);
                return found;
            }
        }

        return new FxRateLookupResponse(
                "FX_UNAVAILABLE_PER_CURRENCY_ONLY",
                base,
                quote,
                null,
                null,
                null,
                null,
                "Live FX rate provider is gated pending Product-Owner approval (OQ-12); cross-currency amounts remain unconverted per BR-15.");
    }

    @Transactional
    public UUID recordCalculationRun(
            UUID userId,
            String calculationType,
            String formulaVersion,
            LocalDate periodStart,
            LocalDate periodEnd,
            String currency,
            Map<String, Object> inputSummary,
            Object outputValues) {
        UUID runId = UuidCreator.getTimeOrderedEpoch();
        CalculationRunEntity entity = new CalculationRunEntity(
                runId,
                userId,
                calculationType,
                formulaVersion,
                AnalyticsOutboxEmitter.currentCorrelationId(),
                periodStart,
                periodEnd,
                normalizeCurrency(currency),
                null,
                jsonMapper.writeValueAsString(inputSummary),
                jsonMapper.writeValueAsString(outputValues),
                clock.instant());
        calculationRunRepository.save(entity);
        return runId;
    }

    private void persistPeriodSummaries(
            UUID userId, DateWindow window, List<CurrencyCashFlowTotals> totals, Instant now) {
        String excludedJson = jsonMapper.writeValueAsString(List.of("REFUND", "TRANSFER", "INVESTMENT_CONTRIBUTION"));
        for (CurrencyCashFlowTotals t : totals) {
            String curr = t.currency().trim();
            BigDecimal income = DeterministicFinanceCalculator.parseMoneyOrZero(t.totalIncome());
            BigDecimal expenses = DeterministicFinanceCalculator.parseMoneyOrZero(t.totalExpenses());
            BigDecimal refunds = DeterministicFinanceCalculator.parseMoneyOrZero(t.totalRefunds());
            BigDecimal transfers = DeterministicFinanceCalculator.parseMoneyOrZero(t.totalTransfers());
            BigDecimal investments = DeterministicFinanceCalculator.parseMoneyOrZero(t.totalInvestmentContributions());
            BigDecimal net = DeterministicFinanceCalculator.parseMoneyOrZero(t.netCashFlow());

            Optional<PeriodFinancialSummaryEntity> existingOpt =
                    summaryRepository.findByUserIdAndPeriodStartAndPeriodEndAndReportingCurrencyAndFormulaVersion(
                            userId,
                            window.startDate(),
                            window.endDate(),
                            curr,
                            DeterministicFinanceCalculator.FORMULA_CASH_FLOW_V1);

            if (existingOpt.isPresent()) {
                PeriodFinancialSummaryEntity existing = existingOpt.get();
                existing.updateTotals(
                        income,
                        expenses,
                        refunds,
                        transfers,
                        investments,
                        net,
                        net,
                        null,
                        window.isPeriodComplete(),
                        window.coverageDisclosure(),
                        excludedJson,
                        now);
                summaryRepository.save(existing);
            } else {
                summaryRepository.save(new PeriodFinancialSummaryEntity(
                        UuidCreator.getTimeOrderedEpoch(),
                        userId,
                        window.startDate(),
                        window.endDate(),
                        curr,
                        income,
                        expenses,
                        refunds,
                        transfers,
                        investments,
                        net,
                        net,
                        null,
                        window.isPeriodComplete(),
                        window.coverageDisclosure(),
                        DeterministicFinanceCalculator.FORMULA_CASH_FLOW_V1,
                        excludedJson,
                        null,
                        now));
            }
        }
    }

    private void upsertDashboardProjection(
            UUID userId,
            String periodKey,
            String reportingCurrency,
            DataAvailabilityStatus expenseStatus,
            DashboardOverviewResponse overview,
            Instant now) {
        String expStatusStr = switch (expenseStatus) {
            case AVAILABLE -> "AVAILABLE";
            case EMPTY -> "EMPTY";
            default -> "UNAVAILABLE";
        };
        String payloadJson = jsonMapper.writeValueAsString(overview);
        Optional<DashboardProjectionEntity> existingOpt =
                projectionRepository.findByUserIdAndPeriodKeyAndReportingCurrency(userId, periodKey, reportingCurrency);
        if (existingOpt.isPresent()) {
            DashboardProjectionEntity existing = existingOpt.get();
            Instant effectiveAsOf = (existing.getExpenseAsOf() != null && existing.getExpenseAsOf().isAfter(now))
                    ? existing.getExpenseAsOf()
                    : now;
            existing.updateProjection(
                    expStatusStr, existing.getPortfolioSourceStatus(), true, payloadJson, effectiveAsOf, now);
            projectionRepository.save(existing);
        } else {
            projectionRepository.save(new DashboardProjectionEntity(
                    UuidCreator.getTimeOrderedEpoch(),
                    userId,
                    periodKey,
                    reportingCurrency,
                    expStatusStr,
                    "UNAVAILABLE",
                    true,
                    payloadJson,
                    now,
                    null,
                    now));
        }
    }

    private record BucketSlice(String key, LocalDate start, LocalDate end) {}

    private static List<BucketSlice> buildTrendSlices(LocalDate fromDate, LocalDate toDate, String granularity) {
        List<BucketSlice> slices = new ArrayList<>();
        if ("WEEKLY".equals(granularity)) {
            LocalDate cursor = fromDate;
            while (!cursor.isAfter(toDate)) {
                LocalDate end = cursor.plusDays(6);
                if (end.isAfter(toDate)) {
                    end = toDate;
                }
                slices.add(new BucketSlice(cursor + ".." + end, cursor, end));
                cursor = end.plusDays(1);
            }
            return slices;
        }
        YearMonth ym = YearMonth.from(fromDate);
        YearMonth endYm = YearMonth.from(toDate);
        while (!ym.isAfter(endYm)) {
            LocalDate start = ym.atDay(1).isBefore(fromDate) ? fromDate : ym.atDay(1);
            LocalDate end = ym.atEndOfMonth().isAfter(toDate) ? toDate : ym.atEndOfMonth();
            slices.add(new BucketSlice(ym.toString(), start, end));
            ym = ym.plusMonths(1);
        }
        return slices;
    }

    private static String buildCombinedCoverageDisclosure(PeriodWindowMeta cur, PeriodWindowMeta base) {
        if (cur.isPeriodComplete() && base.isPeriodComplete()) {
            return null;
        }
        List<String> parts = new ArrayList<>(2);
        if (!cur.isPeriodComplete()) {
            parts.add("Current period (" + cur.periodYm() + "): " + cur.coverageDisclosure());
        }
        if (!base.isPeriodComplete()) {
            parts.add("Baseline period (" + base.periodYm() + "): " + base.coverageDisclosure());
        }
        return String.join(" ", parts);
    }

    public static PeriodYm parsePeriodYm(String raw, String paramName) {
        if (raw == null || raw.isBlank()) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", paramName + " is required and must match YYYY-MM.");
        }
        try {
            return new PeriodYm(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", paramName + " must match YYYY-MM.");
        }
    }

    public static String normalizeCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return Money.DEFAULT_CURRENCY;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY_PATTERN.matcher(upper).matches()) {
            throw AnalyticsApiErrors.of(
                    HttpStatus.BAD_REQUEST,
                    "UNSUPPORTED_CURRENCY",
                    "currency must be a 3-letter uppercase ISO 4217 code.");
        }
        return upper;
    }

    private static String normalizeOptionalCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return normalizeCurrency(raw);
    }
}
