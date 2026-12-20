package com.finmind.analytics.application;

import com.finmind.analytics.api.AnalyticsDtos.*;
import com.finmind.common.finance.FinancialWireModels.FxConversionMetadata;
import com.finmind.common.finance.FinancialWireModels.FxStatus;
import com.finmind.common.finance.Money;
import com.finmind.common.finance.PeriodYm;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure deterministic BigDecimal financial calculator for analytics-service (BR-09, BR-12, BR-15, AC-13, AC-17).
 * Zero binary floating-point arithmetic, zero LLM delegation, zero cross-currency summation without sourced FX.
 */
public final class DeterministicFinanceCalculator {

    public static final String FORMULA_CASH_FLOW_V1 = "CASHFLOW_INCOME_MINUS_EXPENSE_V1";
    public static final String FORMULA_MOM_EXPENSE_V1 = "MOM_EXPENSE_DELTA_V1";
    public static final String FORMULA_SAVINGS_GATED_OQ26 = "SAVINGS_RATE_GATED_OQ_26";
    public static final String FORMULA_PORTFOLIO_UNAVAILABLE = "PORTFOLIO_M6_UNAVAILABLE";
    public static final String FORMULA_NET_WORTH_PARTIAL = "NET_WORTH_PARTIAL_BR05";

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);

    private DeterministicFinanceCalculator() {}

    public static String formatMoney(BigDecimal value) {
        return value.setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP).toPlainString();
    }

    public static BigDecimal parseMoneyOrZero(String raw) {
        if (raw == null || raw.isBlank()) {
            return ZERO_MONEY;
        }
        return new BigDecimal(raw.trim()).setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
    }

    public static String computePercentageDelta(BigDecimal current, BigDecimal baseline) {
        if (baseline == null || baseline.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal delta = current.subtract(baseline);
        return delta.multiply(HUNDRED).divide(baseline, 4, RoundingMode.HALF_UP).toPlainString();
    }

    public static FxConversionMetadata buildFxMetadata(
            String reportingCurrency, Collection<String> currenciesPresent) {
        boolean hasForeign = currenciesPresent.stream()
                .map(String::trim)
                .anyMatch(c -> !c.equalsIgnoreCase(reportingCurrency));
        if (!hasForeign) {
            return new FxConversionMetadata(
                    FxStatus.SINGLE_CURRENCY_NO_FX_NEEDED, reportingCurrency, List.of(), null);
        }
        return new FxConversionMetadata(
                FxStatus.FX_UNAVAILABLE_PER_CURRENCY_ONLY,
                reportingCurrency,
                List.of(),
                "Cross-currency consolidation is gated pending FX provider approval (OQ-12, OQ-28); returning exact per-currency figures without conversion (BR-15).");
    }

    public static List<CurrencySpendingComparisonDto> computeSpendingComparisons(
            List<UpstreamCurrencyBreakdownGroup> currentGroups,
            List<UpstreamCurrencyBreakdownGroup> baselineGroups) {
        Map<String, UpstreamCurrencyBreakdownGroup> currentByCurr = new HashMap<>();
        Map<String, UpstreamCurrencyBreakdownGroup> baselineByCurr = new HashMap<>();

        if (currentGroups != null) {
            for (UpstreamCurrencyBreakdownGroup g : currentGroups) {
                currentByCurr.put(g.currency().trim(), g);
            }
        }
        if (baselineGroups != null) {
            for (UpstreamCurrencyBreakdownGroup g : baselineGroups) {
                baselineByCurr.put(g.currency().trim(), g);
            }
        }

        Set<String> allCurrencies = new LinkedHashSet<>();
        allCurrencies.addAll(currentByCurr.keySet());
        allCurrencies.addAll(baselineByCurr.keySet());
        List<String> sortedCurrencies = sortCurrencies(allCurrencies);

        List<CurrencySpendingComparisonDto> results = new ArrayList<>(sortedCurrencies.size());
        for (String curr : sortedCurrencies) {
            UpstreamCurrencyBreakdownGroup curGroup = currentByCurr.get(curr);
            UpstreamCurrencyBreakdownGroup baseGroup = baselineByCurr.get(curr);

            BigDecimal curTotal = curGroup != null ? parseMoneyOrZero(curGroup.totalAmount()) : ZERO_MONEY;
            BigDecimal baseTotal = baseGroup != null ? parseMoneyOrZero(baseGroup.totalAmount()) : ZERO_MONEY;
            BigDecimal absDelta = curTotal.subtract(baseTotal).setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
            String pctDelta = computePercentageDelta(curTotal, baseTotal);

            Map<UUID, UpstreamCategoryItem> curCats = new HashMap<>();
            Map<UUID, UpstreamCategoryItem> baseCats = new HashMap<>();
            Map<UUID, String> catNames = new HashMap<>();

            if (curGroup != null && curGroup.categories() != null) {
                for (UpstreamCategoryItem item : curGroup.categories()) {
                    curCats.put(item.categoryId(), item);
                    catNames.put(item.categoryId(), item.categoryName());
                }
            }
            if (baseGroup != null && baseGroup.categories() != null) {
                for (UpstreamCategoryItem item : baseGroup.categories()) {
                    baseCats.put(item.categoryId(), item);
                    catNames.putIfAbsent(item.categoryId(), item.categoryName());
                }
            }

            List<CategoryDeltaDto> catDeltas = new ArrayList<>(catNames.size());
            for (Map.Entry<UUID, String> entry : catNames.entrySet()) {
                UUID catId = entry.getKey();
                BigDecimal curAmt =
                        curCats.containsKey(catId) ? parseMoneyOrZero(curCats.get(catId).amount()) : ZERO_MONEY;
                BigDecimal baseAmt =
                        baseCats.containsKey(catId) ? parseMoneyOrZero(baseCats.get(catId).amount()) : ZERO_MONEY;
                BigDecimal catAbs = curAmt.subtract(baseAmt).setScale(Money.MONETARY_SCALE, RoundingMode.HALF_UP);
                String catPct = computePercentageDelta(curAmt, baseAmt);

                catDeltas.add(new CategoryDeltaDto(
                        catId,
                        entry.getValue(),
                        formatMoney(curAmt),
                        formatMoney(baseAmt),
                        formatMoney(catAbs),
                        catPct));
            }

            catDeltas.sort(Comparator.comparing((CategoryDeltaDto d) -> new BigDecimal(d.currentAmount()))
                    .reversed()
                    .thenComparing((CategoryDeltaDto d) -> new BigDecimal(d.baselineAmount()), Comparator.reverseOrder())
                    .thenComparing(CategoryDeltaDto::categoryName, String.CASE_INSENSITIVE_ORDER));

            results.add(new CurrencySpendingComparisonDto(
                    curr,
                    formatMoney(curTotal),
                    formatMoney(baseTotal),
                    formatMoney(absDelta),
                    pctDelta,
                    catDeltas));
        }

        return results;
    }

    public static PeriodWindowMeta buildPeriodWindowMeta(PeriodYm period, LocalDate todayUtc) {
        boolean complete = period.isCompleteAsOf(todayUtc);
        String disclosure = null;
        if (!complete) {
            LocalDate effectiveThrough = todayUtc.isBefore(period.startDate()) ? period.startDate() : todayUtc;
            disclosure = "Partial month through " + effectiveThrough
                    + " (calendar-month basis; fiscal-year reporting rules pending OQ-34).";
        }
        return new PeriodWindowMeta(period.value(), period.startDate(), period.endDate(), complete, disclosure);
    }

    public static List<String> sortCurrencies(Collection<String> currencies) {
        List<String> list = new ArrayList<>(currencies);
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
