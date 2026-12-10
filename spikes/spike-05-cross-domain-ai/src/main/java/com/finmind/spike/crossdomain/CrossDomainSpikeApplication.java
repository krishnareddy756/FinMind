package com.finmind.spike.crossdomain;

import com.finmind.spike.crossdomain.CrossDomainContracts.CashFlowResult;
import com.finmind.spike.crossdomain.CrossDomainContracts.CrossDomainSynthesis;
import com.finmind.spike.crossdomain.CrossDomainContracts.DataOrigin;
import com.finmind.spike.crossdomain.CrossDomainContracts.HoldingFixture;
import com.finmind.spike.crossdomain.CrossDomainContracts.MatchedNewsItem;
import com.finmind.spike.crossdomain.CrossDomainContracts.PortfolioSnapshotResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.stereotype.Component;

@SpringBootApplication
public class CrossDomainSpikeApplication {

    /**
     * EXPLICITLY LABELLED LOCAL FIXTURE (NOT live INDmoney MCP evidence).
     * Supports toggling connected vs disconnected state to prove AC-13 (unavailable != zero).
     */
    @Component
    public static class PortfolioFixtureTool {

        private boolean connected = true;

        public void setConnected(boolean connected) {
            this.connected = connected;
        }

        @Tool(description = "Read-only portfolio holdings and deterministic allocation summary. Returns UNAVAILABLE with null totalValue if provider is disconnected.")
        public PortfolioSnapshotResult getPortfolioSummary() {
            if (!connected) {
                return new PortfolioSnapshotResult(
                        "UNAVAILABLE",
                        DataOrigin.LOCAL_FIXTURE_NOT_LIVE_INDMONEY,
                        "UNCONNECTED_PROVIDER",
                        null,
                        "INR",
                        null,
                        List.of(),
                        Map.of()
                );
            }

            List<HoldingFixture> holdings = List.of(
                    new HoldingFixture("INFY", "NSE", "Infosys Ltd", "INR", new BigDecimal("300000.00")),
                    new HoldingFixture("HDFCBANK", "NSE", "HDFC Bank Ltd", "INR", new BigDecimal("200000.00"))
            );
            BigDecimal total = holdings.stream()
                    .map(HoldingFixture::currentValue)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);

            Map<String, BigDecimal> allocation = new LinkedHashMap<>();
            for (HoldingFixture h : holdings) {
                BigDecimal pct = h.currentValue()
                        .multiply(BigDecimal.valueOf(100))
                        .divide(total, 2, RoundingMode.HALF_UP);
                allocation.put(h.symbol(), pct);
            }

            return new PortfolioSnapshotResult(
                    "AVAILABLE",
                    DataOrigin.LOCAL_FIXTURE_NOT_LIVE_INDMONEY,
                    "LOCAL_FIXTURE_PORTFOLIO",
                    Instant.parse("2026-12-10T06:00:00Z"),
                    "INR",
                    total,
                    holdings,
                    allocation
            );
        }
    }

    /**
     * EXPLICITLY LABELLED LOCAL FIXTURE (NOT live Marketaux/GNews provider evidence).
     * Proves attribution fields (AC-09) and non-causal match explanation contract (BR-11, AC-10).
     */
    @Component
    public static class NewsFixtureTool {

        @Tool(description = "Read-only news lookup matching provided ticker symbols with publisher attribution, UTC timestamps, source links, and non-causal match reasons.")
        public List<MatchedNewsItem> findNewsForSymbols(
                @ToolParam(description = "List of ticker symbols such as INFY or AAPL") List<String> symbols
        ) {
            if (symbols == null || symbols.isEmpty()) {
                return List.of();
            }
            Set<String> upper = symbols.stream().map(String::toUpperCase).collect(Collectors.toSet());
            List<MatchedNewsItem> results = new ArrayList<>();
            if (upper.contains("INFY")) {
                results.add(new MatchedNewsItem(
                        "Infosys announces multi-year cloud modernization partnership",
                        "Sample Financial Wire (Fixture)",
                        Instant.parse("2026-12-09T14:30:00Z"),
                        "https://example.invalid/news/infy-cloud-partnership",
                        "INFY",
                        "Matched ticker INFY (NSE) in user holdings/watchlist; association only, not a causal claim.",
                        false,
                        DataOrigin.LOCAL_FIXTURE_NOT_LIVE_NEWS_PROVIDER
                ));
            }
            if (upper.contains("AAPL")) {
                results.add(new MatchedNewsItem(
                        "Apple expands services footprint across emerging markets",
                        "Sample US Market Wire (Fixture)",
                        Instant.parse("2026-12-09T18:15:00Z"),
                        "https://example.invalid/news/aapl-services-update",
                        "AAPL",
                        "Matched ticker AAPL (NASDAQ) in user watchlist; association only, not a causal claim.",
                        false,
                        DataOrigin.LOCAL_FIXTURE_NOT_LIVE_NEWS_PROVIDER
                ));
            }
            return results;
        }
    }

    /**
     * Deterministic expense analytics tool (BR-09, DEC-12 INR).
     */
    @Component
    public static class DeterministicCashFlowTool {

        @Tool(description = "Deterministic monthly cash-flow summary in INR for YYYY-MM period.")
        public CashFlowResult getMonthlyCashFlow(
                @ToolParam(description = "Month in YYYY-MM format") String period
        ) {
            BigDecimal income = new BigDecimal("200000.00");
            BigDecimal netExpenses = new BigDecimal("62000.00");
            BigDecimal surplus = income.subtract(netExpenses).setScale(2, RoundingMode.HALF_UP);
            return new CashFlowResult(
                    period,
                    "INR",
                    income,
                    netExpenses,
                    surplus,
                    DataOrigin.DETERMINISTIC_BACKEND_CALC
            );
        }
    }

    @Component
    public static class CrossDomainOrchestrator {

        private final PortfolioFixtureTool portfolioTool;
        private final NewsFixtureTool newsTool;
        private final DeterministicCashFlowTool cashFlowTool;

        public CrossDomainOrchestrator(PortfolioFixtureTool portfolioTool,
                                       NewsFixtureTool newsTool,
                                       DeterministicCashFlowTool cashFlowTool) {
            this.portfolioTool = portfolioTool;
            this.newsTool = newsTool;
            this.cashFlowTool = cashFlowTool;
        }

        public CrossDomainSynthesis assembleCrossDomainContext(String period, List<String> watchlistSymbols) {
            PortfolioSnapshotResult portfolio = portfolioTool.getPortfolioSummary();
            CashFlowResult cashFlow = cashFlowTool.getMonthlyCashFlow(period);

            List<String> unavailable = new ArrayList<>();
            List<String> caveats = new ArrayList<>();
            List<String> symbolsToQuery = new ArrayList<>();

            if ("UNAVAILABLE".equals(portfolio.status())) {
                unavailable.add("portfolio");
                caveats.add("Portfolio data is unavailable (provider disconnected). Not treated as zero value.");
            } else {
                portfolio.holdings().forEach(h -> symbolsToQuery.add(h.symbol()));
            }
            if (watchlistSymbols != null) {
                symbolsToQuery.addAll(watchlistSymbols);
            }

            List<MatchedNewsItem> news = newsTool.findNewsForSymbols(symbolsToQuery);
            caveats.add("News relevance indicates ticker/entity association only, never proof of price causation (BR-11).");
            caveats.add("Informational synthesis only; no buy/sell recommendation or investment execution (BR-02, BR-13).");

            return new CrossDomainSynthesis(
                    !unavailable.isEmpty(),
                    unavailable,
                    portfolio,
                    news,
                    cashFlow,
                    caveats
            );
        }
    }
}
