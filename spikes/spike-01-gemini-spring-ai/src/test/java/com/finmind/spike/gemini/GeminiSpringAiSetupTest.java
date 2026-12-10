package com.finmind.spike.gemini;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

/**
 * Offline configuration & wiring verification for Spike 1 (Spring Boot 4.2.0 + Spring AI 2.1.0).
 * NOTE: This test verifies dependency compatibility, auto-configuration, tool schema generation,
 * structured output schema generation, and secret log hygiene. It is NOT live Gemini evidence.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
        "spring.ai.google.genai.api-key=TEST_SENTINEL_KEY_DO_NOT_LOG_987654",
        "spring.ai.google.genai.chat.options.model=gemini-2.5-flash"
})
class GeminiSpringAiSetupTest {

    @Autowired
    private ChatModel chatModel;

    @Autowired
    private ChatClient.Builder chatClientBuilder;

    @Autowired
    private ChatMemory chatMemory;

    @Autowired
    private DeterministicFinanceTools financeTools;

    @Autowired
    private GeminiSpikeService spikeService;

    @Test
    void contextLoadsGoogleGenAiChatModelWithApiKeyConfiguration(CapturedOutput output) {
        assertThat(chatModel).isInstanceOf(GoogleGenAiChatModel.class);
        assertThat(chatClientBuilder).isNotNull();
        assertThat(chatMemory).isNotNull();
        assertThat(spikeService).isNotNull();

        // AC-15: Verify configured API key sentinel is never written to startup logs
        assertThat(output.getAll()).doesNotContain("TEST_SENTINEL_KEY_DO_NOT_LOG_987654");
    }

    @Test
    void beanOutputConverterGeneratesJsonSchemaForFinancialAnswer() {
        BeanOutputConverter<FinancialAnswer> converter = new BeanOutputConverter<>(FinancialAnswer.class);
        String jsonSchema = converter.getJsonSchema();

        assertThat(jsonSchema)
                .contains("\"summary\"")
                .contains("\"currency\"")
                .contains("\"reportingPeriod\"")
                .contains("\"dataFreshness\"")
                .contains("\"partialData\"")
                .contains("\"calculations\"")
                .contains("\"caveats\"");
    }

    @Test
    void deterministicToolRegistersAndComputesExactBigDecimalValues() {
        ToolCallback[] callbacks = MethodToolCallbackProvider.builder()
                .toolObjects(financeTools)
                .build()
                .getToolCallbacks();

        assertThat(callbacks).hasSize(1);
        assertThat(Arrays.stream(callbacks).map(c -> c.getToolDefinition().name()))
                .containsExactly("calculateSavingsRate");
        assertThat(callbacks[0].getToolDefinition().inputSchema())
                .contains("period")
                .contains("totalIncome")
                .contains("totalExpenses");

        DeterministicFinanceTools.SavingsRateResult result = financeTools.calculateSavingsRate(
                "2026-11",
                new BigDecimal("185000.00"),
                new BigDecimal("74250.50")
        );

        assertThat(result.currency()).isEqualTo("INR");
        assertThat(result.netSavings()).isEqualByComparingTo("110749.50");
        assertThat(result.savingsRatePercent()).isEqualByComparingTo("59.86");
    }
}
