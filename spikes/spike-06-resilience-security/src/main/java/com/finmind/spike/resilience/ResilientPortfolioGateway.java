package com.finmind.spike.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Fault-isolated provider gateway exercising MCP-05, A-MCS-04, A-MCS-05, A-ERR-01, A-ERR-09, A-ERR-10, A-ERR-11.
 */
public class ResilientPortfolioGateway {

    public static final int MAX_RESPONSE_BYTES = 65_536;

    public record PortfolioFetchEnvelope(
            String correlationId,
            boolean partial,
            boolean stale,
            String dataFreshness, // FRESH | STALE | UNAVAILABLE
            Instant retrievedAt,
            String currency,
            BigDecimal totalValue,
            List<String> failedSources,
            String userSafeMessage
    ) {}

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final TimeLimiter timeLimiter;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, PortfolioFetchEnvelope> staleCache = new ConcurrentHashMap<>();

    public ResilientPortfolioGateway(String baseUrl, Duration timeout, int maxRetries) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) timeout.toMillis());
        factory.setReadTimeout((int) timeout.toMillis());

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
        this.objectMapper = new ObjectMapper();

        this.circuitBreaker = CircuitBreaker.of("portfolio-mcp",
                CircuitBreakerConfig.custom()
                        .slidingWindowSize(3)
                        .minimumNumberOfCalls(3)
                        .failureRateThreshold(50f)
                        .waitDurationInOpenState(Duration.ofSeconds(30))
                        .build());

        this.retry = Retry.of("portfolio-mcp",
                RetryConfig.custom()
                        .maxAttempts(maxRetries + 1)
                        .waitDuration(Duration.ofMillis(50))
                        .build());

        this.timeLimiter = TimeLimiter.of("portfolio-mcp",
                TimeLimiterConfig.custom()
                        .timeoutDuration(timeout)
                        .cancelRunningFuture(true)
                        .build());
    }

    public void seedStaleCache(String userId, BigDecimal value, String currency, Instant retrievedAt) {
        staleCache.put(userId, new PortfolioFetchEnvelope(
                UUID.randomUUID().toString(),
                false,
                true,
                "STALE",
                retrievedAt,
                currency,
                value,
                List.of(),
                "Cached portfolio value from " + retrievedAt
        ));
    }

    public CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }

    public PortfolioFetchEnvelope fetchPortfolio(String userId) {
        String correlationId = UUID.randomUUID().toString();
        Callable<PortfolioFetchEnvelope> timedCall = TimeLimiter.decorateFutureSupplier(
                timeLimiter,
                () -> executor.submit(() -> executeAndValidate(userId, correlationId))
        );
        Callable<PortfolioFetchEnvelope> protectedCall = CircuitBreaker.decorateCallable(
                circuitBreaker,
                Retry.decorateCallable(retry, timedCall)
        );

        try {
            return protectedCall.call();
        } catch (Exception ex) {
            PortfolioFetchEnvelope cached = staleCache.get(userId);
            if (cached != null) {
                return new PortfolioFetchEnvelope(
                        correlationId,
                        true,
                        true,
                        "STALE",
                        cached.retrievedAt(),
                        cached.currency(),
                        cached.totalValue(),
                        List.of("portfolio"),
                        "Portfolio provider is currently unavailable. Showing stale cached values from " + cached.retrievedAt() + "."
                );
            }
            return new PortfolioFetchEnvelope(
                    correlationId,
                    true,
                    false,
                    "UNAVAILABLE",
                    null,
                    "INR",
                    null,
                    List.of("portfolio"),
                    "Portfolio data is currently unavailable. Please retry shortly (ref: " + correlationId + ")."
            );
        }
    }

    private PortfolioFetchEnvelope executeAndValidate(String userId, String correlationId) throws Exception {
        byte[] rawBytes = restClient.get()
                .uri("/mcp/portfolio/{userId}", userId)
                .retrieve()
                .body(byte[].class);

        if (rawBytes == null || rawBytes.length == 0) {
            throw new IllegalStateException("Empty provider response");
        }
        if (rawBytes.length > MAX_RESPONSE_BYTES) {
            throw new IllegalStateException("Provider payload exceeded max response size limit");
        }

        String rawJson = new String(rawBytes, StandardCharsets.UTF_8);
        JsonNode root = objectMapper.readTree(rawJson);
        if (!root.hasNonNull("currency") || !root.hasNonNull("totalValue") || !root.hasNonNull("retrievedAt")) {
            throw new IllegalArgumentException("Malformed provider payload: missing required provenance fields");
        }

        String currency = root.get("currency").asString();
        BigDecimal totalValue = new BigDecimal(root.get("totalValue").asString());
        Instant retrievedAt = Instant.parse(root.get("retrievedAt").asString());

        PortfolioFetchEnvelope fresh = new PortfolioFetchEnvelope(
                correlationId,
                false,
                false,
                "FRESH",
                retrievedAt,
                currency,
                totalValue,
                List.of(),
                "Portfolio data retrieved successfully."
        );
        staleCache.put(userId, fresh);
        return fresh;
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
