package com.finmind.analytics.client;

import com.finmind.analytics.api.AnalyticsDtos.UpstreamExpenseBreakdown;
import com.finmind.analytics.api.AnalyticsDtos.UpstreamPeriodSummary;
import com.finmind.analytics.config.AnalyticsPolicyProperties;
import com.finmind.common.web.CorrelationIdFilter;
import java.time.LocalDate;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Synchronous internal REST adapter calling expense-service (/internal/v1/expenses/*)
 * with propagated user JWT, correlation ID, bounded timeouts, and Resilience4j circuit breaking.
 * Never accesses expense_db directly (DEC-05).
 */
@Component
public class ExpenseInternalClient {

    private static final Logger log = LoggerFactory.getLogger(ExpenseInternalClient.class);

    public record UpstreamFetchResult<T>(boolean available, T payload, String failureMessage) {
        public static <T> UpstreamFetchResult<T> ok(T payload) {
            return new UpstreamFetchResult<>(true, payload, null);
        }

        public static <T> UpstreamFetchResult<T> unavailable(String reason) {
            return new UpstreamFetchResult<>(false, null, reason);
        }
    }

    private final AnalyticsPolicyProperties properties;
    private final CircuitBreakerFactory<?, ?> circuitBreakerFactory;

    public ExpenseInternalClient(
            AnalyticsPolicyProperties properties, CircuitBreakerFactory<?, ?> circuitBreakerFactory) {
        this.properties = properties;
        this.circuitBreakerFactory = circuitBreakerFactory;
    }

    public UpstreamFetchResult<UpstreamPeriodSummary> fetchPeriodSummary(
            String bearerToken, LocalDate fromDate, LocalDate toDate) {
        CircuitBreaker cb = circuitBreakerFactory.create("expenseServiceInternal");
        return cb.run(
                () -> {
                    UpstreamPeriodSummary body = buildClient()
                            .get()
                            .uri(uriBuilder -> uriBuilder
                                    .path("/internal/v1/expenses/period-summary")
                                    .queryParam("fromDate", fromDate)
                                    .queryParam("toDate", toDate)
                                    .build())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                            .header(CorrelationIdFilter.HEADER_NAME, resolveCorrelationId())
                            .accept(MediaType.APPLICATION_JSON)
                            .retrieve()
                            .body(UpstreamPeriodSummary.class);
                    if (body == null) {
                        return UpstreamFetchResult.unavailable("Empty period summary response from expense-service.");
                    }
                    return UpstreamFetchResult.ok(body);
                },
                throwable -> {
                    log.warn(
                            "Degrading expense-service period-summary call cleanly (from={}, to={}): {}",
                            fromDate,
                            toDate,
                            throwable.getMessage());
                    return UpstreamFetchResult.unavailable(
                            "Expense service is temporarily unavailable; displaying explicit unavailable status.");
                });
    }

    public UpstreamFetchResult<UpstreamExpenseBreakdown> fetchCategoryBreakdown(
            String bearerToken, LocalDate fromDate, LocalDate toDate, String txType, String currency) {
        CircuitBreaker cb = circuitBreakerFactory.create("expenseServiceInternal");
        return cb.run(
                () -> {
                    UpstreamExpenseBreakdown body = buildClient()
                            .get()
                            .uri(uriBuilder -> {
                                var b = uriBuilder
                                        .path("/internal/v1/expenses/category-breakdown")
                                        .queryParam("fromDate", fromDate)
                                        .queryParam("toDate", toDate)
                                        .queryParam("txType", txType != null ? txType : "EXPENSE");
                                if (currency != null && !currency.isBlank()) {
                                    b.queryParam("currency", currency);
                                }
                                return b.build();
                            })
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                            .header(CorrelationIdFilter.HEADER_NAME, resolveCorrelationId())
                            .accept(MediaType.APPLICATION_JSON)
                            .retrieve()
                            .body(UpstreamExpenseBreakdown.class);
                    if (body == null) {
                        return UpstreamFetchResult.unavailable(
                                "Empty category breakdown response from expense-service.");
                    }
                    return UpstreamFetchResult.ok(body);
                },
                throwable -> {
                    log.warn(
                            "Degrading expense-service category-breakdown call cleanly (from={}, to={}): {}",
                            fromDate,
                            toDate,
                            throwable.getMessage());
                    return UpstreamFetchResult.unavailable(
                            "Expense service is temporarily unavailable; displaying explicit unavailable status.");
                });
    }

    private RestClient buildClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(250, properties.getClients().getConnectTimeoutMs()));
        factory.setReadTimeout(Math.max(250, properties.getClients().getReadTimeoutMs()));
        return RestClient.builder()
                .baseUrl(properties.getClients().getExpenseBaseUrl())
                .requestFactory(factory)
                .build();
    }

    private static String resolveCorrelationId() {
        String mdc = MDC.get(CorrelationIdFilter.MDC_KEY);
        return (mdc != null && !mdc.isBlank()) ? mdc : UUID.randomUUID().toString();
    }
}
