package com.finmind.spike.resilience;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

@SpringBootApplication
public class ResilienceSpikeApplication {

    /**
     * Manual expense endpoint with ZERO runtime dependency on Gemini, INDmoney, or News (BR-16, AC-16).
     */
    @RestController
    @RequestMapping("/api/v1/expenses")
    static class IsolatedExpenseController {

        @GetMapping("/manual-summary")
        public ResponseEntity<Map<String, Object>> getManualSummary() {
            return ResponseEntity.ok(Map.of(
                    "status", "AVAILABLE",
                    "currency", "INR",
                    "monthlyExpenseTotal", new BigDecimal("62000.00"),
                    "externalProviderDependency", false
            ));
        }
    }

    /**
     * AI endpoint that gracefully degrades with correlationId when upstream Gemini endpoint is unreachable (A-ERR-03, A-ERR-11).
     */
    @RestController
    @RequestMapping("/api/v1/ai")
    static class ResilientAiController {

        private final RestClient aiUpstreamClient;

        ResilientAiController(@Value("${spike.ai-upstream.base-url:http://localhost:1}") String aiUpstreamBaseUrl) {
            this.aiUpstreamClient = RestClient.builder().baseUrl(aiUpstreamBaseUrl).build();
        }

        @PostMapping("/ask")
        public ResponseEntity<Map<String, Object>> ask() {
            String correlationId = UUID.randomUUID().toString();
            try {
                String body = aiUpstreamClient.post().uri("/v1/generate").retrieve().body(String.class);
                return ResponseEntity.ok(Map.of("correlationId", correlationId, "answer", body == null ? "" : body));
            } catch (Exception ex) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                        "correlationId", correlationId,
                        "error", "AI_SERVICE_UNAVAILABLE",
                        "message", "AI CFO is temporarily unavailable. Manual expense tracking and dashboard features remain accessible.",
                        "retryable", true
                ));
            }
        }
    }
}
