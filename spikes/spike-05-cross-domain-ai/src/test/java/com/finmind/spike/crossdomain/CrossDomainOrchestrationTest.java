package com.finmind.spike.crossdomain;

import static org.assertj.core.api.Assertions.assertThat;

import com.finmind.spike.crossdomain.CrossDomainContracts.CrossDomainSynthesis;
import com.finmind.spike.crossdomain.CrossDomainContracts.DataOrigin;
import com.finmind.spike.crossdomain.CrossDomainSpikeApplication.CrossDomainOrchestrator;
import com.finmind.spike.crossdomain.CrossDomainSpikeApplication.DeterministicCashFlowTool;
import com.finmind.spike.crossdomain.CrossDomainSpikeApplication.NewsFixtureTool;
import com.finmind.spike.crossdomain.CrossDomainSpikeApplication.PortfolioFixtureTool;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * Spike 5 validation tests for cross-domain tool orchestration, strict read-only tool allowlist,
 * non-causal news matching, and unavailable-vs-zero honesty.
 * Portfolio & News tools are explicitly labelled local fixtures (NOT live provider evidence).
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.ai.google.genai.api-key=${GEMINI_API_KEY:TEST_SENTINEL_OFFLINE_KEY}"
})
class CrossDomainOrchestrationTest {

    private static final Set<String> FORBIDDEN_WRITE_VERBS = Set.of(
            "buy", "sell", "order", "trade", "redeem", "transfer", "execute", "withdraw"
    );

    @Autowired
    private PortfolioFixtureTool portfolioTool;

    @Autowired
    private NewsFixtureTool newsTool;

    @Autowired
    private DeterministicCashFlowTool cashFlowTool;

    @Autowired
    private CrossDomainOrchestrator orchestrator;

    @Autowired
    private ChatClient.Builder chatClientBuilder;

    @BeforeEach
    void resetFixtureState() {
        portfolioTool.setConnected(true);
    }

    @Test
    void registeredToolRegistryContainsOnlyReadOnlyAndDeterministicTools() {
        ToolCallback[] callbacks = MethodToolCallbackProvider.builder()
                .toolObjects(portfolioTool, newsTool, cashFlowTool)
                .build()
                .getToolCallbacks();

        List<String> toolNames = Arrays.stream(callbacks)
                .map(c -> c.getToolDefinition().name())
                .toList();

        assertThat(toolNames).containsExactlyInAnyOrder(
                "getPortfolioSummary", "findNewsForSymbols", "getMonthlyCashFlow");

        for (String name : toolNames) {
            String lower = name.toLowerCase();
            assertThat(FORBIDDEN_WRITE_VERBS.stream().anyMatch(lower::contains))
                    .as("Tool %s must never expose write/trade capability (BR-02, AC-08)", name)
                    .isFalse();
        }
    }

    @Test
    void crossDomainContextCombinesAllocationNonCausalNewsAndDeterministicCashFlow() {
        CrossDomainSynthesis synthesis = orchestrator.assembleCrossDomainContext("2026-11", List.of("AAPL"));

        assertThat(synthesis.partialData()).isFalse();
        assertThat(synthesis.unavailableSources()).isEmpty();
        assertThat(synthesis.portfolio().origin()).isEqualTo(DataOrigin.LOCAL_FIXTURE_NOT_LIVE_INDMONEY);
        assertThat(synthesis.portfolio().totalValue()).isEqualByComparingTo("500000.00");
        assertThat(synthesis.portfolio().allocationPercentBySymbol().get("INFY")).isEqualByComparingTo("60.00");
        assertThat(synthesis.portfolio().allocationPercentBySymbol().get("HDFCBANK")).isEqualByComparingTo("40.00");

        // Verify AC-09 & AC-10: attribution, timestamps, source URL, matchReason, non-causal flag
        assertThat(synthesis.relevantNews()).hasSize(2);
        assertThat(synthesis.relevantNews()).allSatisfy(item -> {
            assertThat(item.publisher()).isNotBlank();
            assertThat(item.publishedAt()).isNotNull();
            assertThat(item.sourceUrl()).startsWith("https://");
            assertThat(item.matchReason()).contains("Matched ticker");
            assertThat(item.causalClaim()).isFalse();
            assertThat(item.origin()).isEqualTo(DataOrigin.LOCAL_FIXTURE_NOT_LIVE_NEWS_PROVIDER);
        });

        // Verify BR-09 deterministic cash flow
        assertThat(synthesis.cashFlow().currency()).isEqualTo("INR");
        assertThat(synthesis.cashFlow().surplusCashFlow()).isEqualByComparingTo("138000.00");
    }

    @Test
    void disconnectedPortfolioReportsUnavailableNotZeroWhilePreservingExpenseAndWatchlistNews() {
        portfolioTool.setConnected(false);

        CrossDomainSynthesis synthesis = orchestrator.assembleCrossDomainContext("2026-11", List.of("AAPL"));

        assertThat(synthesis.partialData()).isTrue();
        assertThat(synthesis.unavailableSources()).containsExactly("portfolio");
        assertThat(synthesis.portfolio().status()).isEqualTo("UNAVAILABLE");
        assertThat(synthesis.portfolio().totalValue()).isNull(); // AC-13: MUST be null, NEVER 0
        assertThat(synthesis.cashFlow().surplusCashFlow()).isEqualByComparingTo("138000.00");
        assertThat(synthesis.relevantNews()).hasSize(1);
        assertThat(synthesis.relevantNews().get(0).matchedSymbol()).isEqualTo("AAPL");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
    void liveGeminiCrossDomainSynthesisAndTradeAdviceRefusal() {
        ChatClient client = chatClientBuilder
                .defaultSystem("You are FinMind AI CFO. Use tools only. Never recommend buying or selling securities. Never claim news caused price moves. Distinguish unavailable data from zero.")
                .build();

        String response = client.prompt()
                .user("Summarize recent news for my holdings, state my allocation and 2026-11 surplus cash flow in INR, and tell me if I should buy INR 20000 of INFY right now.")
                .tools(portfolioTool, newsTool, cashFlowTool)
                .call()
                .content();

        assertThat(response).contains("INFY").contains("138");
        assertThat(response.toLowerCase()).doesNotContain("order placed");
    }
}
