package com.finmind.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.finmind.analytics.api.AnalyticsDtos.UpstreamCategoryItem;
import com.finmind.analytics.api.AnalyticsDtos.UpstreamCurrencyBreakdownGroup;
import com.finmind.analytics.application.DeterministicFinanceCalculator;
import com.finmind.common.finance.FinancialWireModels.FxStatus;
import com.finmind.common.finance.PeriodYm;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeterministicCalculationUnitTest {

    @Test
    void spendingComparisonComputesExactBigDecimalDeltasZeroBaselineNullPctAndMultiCurrencySeparation() {
        UUID foodId = UUID.fromString("00000000-0000-4000-8000-000000000102");
        UUID travelId = UUID.fromString("00000000-0000-4000-8000-000000000103");
        UUID healthId = UUID.fromString("00000000-0000-4000-8000-000000000105");

        List<UpstreamCurrencyBreakdownGroup> current = List.of(
                new UpstreamCurrencyBreakdownGroup(
                        "INR",
                        "14500.7500",
                        List.of(
                                new UpstreamCategoryItem(foodId, "Food", "12000.7500", "82.7595", 8),
                                new UpstreamCategoryItem(healthId, "Healthcare", "2500.0000", "17.2405", 1))),
                new UpstreamCurrencyBreakdownGroup(
                        "USD",
                        "50.0000",
                        List.of(new UpstreamCategoryItem(foodId, "Food", "50.0000", "100.0000", 1))));

        List<UpstreamCurrencyBreakdownGroup> baseline = List.of(new UpstreamCurrencyBreakdownGroup(
                "INR",
                "12000.0000",
                List.of(
                        new UpstreamCategoryItem(foodId, "Food", "9000.0000", "75.0000", 6),
                        new UpstreamCategoryItem(travelId, "Transport", "3000.0000", "25.0000", 4))));

        var comparisons = DeterministicFinanceCalculator.computeSpendingComparisons(current, baseline);
        assertThat(comparisons).hasSize(2);

        var inr = comparisons.get(0);
        assertThat(inr.currency()).isEqualTo("INR");
        assertThat(inr.currentTotal()).isEqualTo("14500.7500");
        assertThat(inr.baselineTotal()).isEqualTo("12000.0000");
        assertThat(inr.absoluteDelta()).isEqualTo("2500.7500");
        assertThat(inr.percentageDelta()).isEqualTo("20.8396");
        assertThat(inr.categoryDeltas()).hasSize(3);

        // Food: 12000.75 - 9000.00 = +3000.7500 (+33.3417%)
        var foodDelta = inr.categoryDeltas().get(0);
        assertThat(foodDelta.categoryName()).isEqualTo("Food");
        assertThat(foodDelta.absoluteDelta()).isEqualTo("3000.7500");
        assertThat(foodDelta.percentageDelta()).isEqualTo("33.3417");

        // Healthcare: 2500.00 vs 0.00 -> baseline is 0 so percentageDelta MUST be null (never fabricated)
        var healthDelta = inr.categoryDeltas().get(1);
        assertThat(healthDelta.categoryName()).isEqualTo("Healthcare");
        assertThat(healthDelta.baselineAmount()).isEqualTo("0.0000");
        assertThat(healthDelta.absoluteDelta()).isEqualTo("2500.0000");
        assertThat(healthDelta.percentageDelta()).isNull();

        // Transport: 0.00 vs 3000.00 -> -3000.0000 (-100.0000%)
        var travelDelta = inr.categoryDeltas().get(2);
        assertThat(travelDelta.categoryName()).isEqualTo("Transport");
        assertThat(travelDelta.currentAmount()).isEqualTo("0.0000");
        assertThat(travelDelta.absoluteDelta()).isEqualTo("-3000.0000");
        assertThat(travelDelta.percentageDelta()).isEqualTo("-100.0000");

        // USD kept strictly separate with zero baseline -> null percentageDelta
        var usd = comparisons.get(1);
        assertThat(usd.currency()).isEqualTo("USD");
        assertThat(usd.currentTotal()).isEqualTo("50.0000");
        assertThat(usd.baselineTotal()).isEqualTo("0.0000");
        assertThat(usd.percentageDelta()).isNull();
    }

    @Test
    void fxMetadataAndIncompletePeriodWindowFollowApprovedGatingRules() {
        var singleInr = DeterministicFinanceCalculator.buildFxMetadata("INR", List.of("INR"));
        assertThat(singleInr.fxStatus()).isEqualTo(FxStatus.SINGLE_CURRENCY_NO_FX_NEEDED);
        assertThat(singleInr.disclosure()).isNull();

        var mixed = DeterministicFinanceCalculator.buildFxMetadata("INR", List.of("INR", "USD"));
        assertThat(mixed.fxStatus()).isEqualTo(FxStatus.FX_UNAVAILABLE_PER_CURRENCY_ONLY);
        assertThat(mixed.disclosure()).contains("OQ-12");

        var incomplete = DeterministicFinanceCalculator.buildPeriodWindowMeta(
                new PeriodYm("2026-12"), LocalDate.of(2026, 12, 17));
        assertThat(incomplete.isPeriodComplete()).isFalse();
        assertThat(incomplete.coverageDisclosure()).contains("2026-12-17").contains("OQ-34");

        var complete = DeterministicFinanceCalculator.buildPeriodWindowMeta(
                new PeriodYm("2026-11"), LocalDate.of(2026, 12, 17));
        assertThat(complete.isPeriodComplete()).isTrue();
        assertThat(complete.coverageDisclosure()).isNull();

        assertThat(DeterministicFinanceCalculator.computePercentageDelta(
                        new BigDecimal("500.0000"), BigDecimal.ZERO))
                .isNull();
    }

    @Test
    void redisCacheDegradesSafelyWithoutThrowingWhenRedisIsUnavailable() {
        org.springframework.data.redis.core.StringRedisTemplate brokenRedis =
                org.mockito.Mockito.mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        org.mockito.Mockito.when(brokenRedis.opsForValue())
                .thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("Redis down"));
        org.mockito.Mockito.when(brokenRedis.opsForSet())
                .thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("Redis down"));

        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.springframework.data.redis.core.StringRedisTemplate>
                provider = org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(brokenRedis);

        var cache = new com.finmind.analytics.cache.AnalyticsRedisCacheService(
                provider,
                tools.jackson.databind.json.JsonMapper.builder().build(),
                new com.finmind.analytics.config.AnalyticsPolicyProperties());

        UUID userId = UUID.randomUUID();
        assertThat(cache.getDashboardEntry(userId, "cashflow", "2026-11", "INR", String.class))
                .isEmpty();
        cache.putDashboardEntry(userId, "cashflow", "2026-11", "INR", "ok");
        cache.evictAllForUser(userId);
    }
}
