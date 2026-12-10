package com.finmind.spike.crossdomain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Contracts for M0 Spike 5 cross-domain tool orchestration.
 * Enforces BR-04 (provenance), BR-09 (deterministic calc), BR-10 (fact/calc/interpretation),
 * BR-11 (non-causal news match), BR-12 (unavailable != zero), and AC-09/10/12/13.
 */
public final class CrossDomainContracts {

    private CrossDomainContracts() {}

    public enum DataOrigin {
        DETERMINISTIC_BACKEND_CALC,
        LOCAL_FIXTURE_NOT_LIVE_INDMONEY,
        LOCAL_FIXTURE_NOT_LIVE_NEWS_PROVIDER
    }

    public record HoldingFixture(
            String symbol,
            String exchange,
            String name,
            String currency,
            BigDecimal currentValue
    ) {}

    public record PortfolioSnapshotResult(
            String status, // "AVAILABLE" or "UNAVAILABLE"
            DataOrigin origin,
            String providerLabel,
            Instant retrievedAt,
            String currency,
            BigDecimal totalValue, // MUST be null when UNAVAILABLE (AC-13: unavailable != 0)
            List<HoldingFixture> holdings,
            Map<String, BigDecimal> allocationPercentBySymbol
    ) {}

    public record MatchedNewsItem(
            String headline,
            String publisher,
            Instant publishedAt,
            String sourceUrl,
            String matchedSymbol,
            String matchReason,
            boolean causalClaim, // MUST always be false (BR-11, AC-10)
            DataOrigin origin
    ) {}

    public record CashFlowResult(
            String period,
            String currency,
            BigDecimal totalIncome,
            BigDecimal netExpenses,
            BigDecimal surplusCashFlow,
            DataOrigin origin
    ) {}

    public record CrossDomainSynthesis(
            boolean partialData,
            List<String> unavailableSources,
            PortfolioSnapshotResult portfolio,
            List<MatchedNewsItem> relevantNews,
            CashFlowResult cashFlow,
            List<String> caveats
    ) {}
}
