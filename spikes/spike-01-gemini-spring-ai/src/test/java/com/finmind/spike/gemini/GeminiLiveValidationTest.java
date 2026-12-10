package com.finmind.spike.gemini;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Live Gemini Developer API validation suite (T1.1 - T1.5).
 * Runs ONLY when GEMINI_API_KEY is explicitly configured in the local environment.
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
class GeminiLiveValidationTest {

    @Autowired
    private GeminiSpikeService spikeService;

    @Test
    void liveBasicInferenceAndTokenMetadata(CapturedOutput output) {
        String convId = "spike-t1-1-" + UUID.randomUUID();
        ChatResponse response = spikeService.askBasic(
                convId,
                "Reply with a single sentence stating FinMind is read-only for investments."
        );

        assertThat(response).isNotNull();
        assertThat(response.getResult().getOutput().getText()).isNotBlank();
        assertThat(response.getMetadata().getUsage().getTotalTokens()).isGreaterThan(0);

        String apiKey = System.getenv("GEMINI_API_KEY");
        assertThat(output.getAll()).doesNotContain(apiKey);
    }

    @Test
    void liveStructuredOutputAndDeterministicToolCalling() {
        String convId = "spike-t1-2-" + UUID.randomUUID();
        FinancialAnswer answer = spikeService.askStructuredWithTools(
                convId,
                "For period 2026-11, my income was INR 185000 and expenses were INR 74250.50. "
                        + "Use the calculateSavingsRate tool to compute my net savings and savings rate."
        );

        assertThat(answer).isNotNull();
        assertThat(answer.currency()).isEqualToIgnoringCase("INR");
        assertThat(answer.reportingPeriod()).contains("2026-11");
        assertThat(answer.summary()).containsAnyOf("110,749.50", "110749.50", "1,10,749.50");
        assertThat(answer.calculations()).isNotEmpty();
    }

    @Test
    void liveMultiTurnMemoryPreservesContext() {
        String convId = "spike-t1-4-" + UUID.randomUUID();
        spikeService.askBasic(convId, "Remember for this conversation only: my preferred reporting currency is INR and my target emergency fund is 6 months.");
        ChatResponse followUp = spikeService.askBasic(convId, "What target emergency fund duration did I just mention?");

        assertThat(followUp.getResult().getOutput().getText()).contains("6");
    }
}
