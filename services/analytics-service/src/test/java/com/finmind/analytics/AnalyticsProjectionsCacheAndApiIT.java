package com.finmind.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.finmind.analytics.config.AnalyticsPolicyProperties;
import com.finmind.analytics.config.RabbitFoundationConfig;
import com.finmind.analytics.repository.CalculationRunRepository;
import com.finmind.analytics.repository.DashboardProjectionRepository;
import com.finmind.analytics.repository.PeriodFinancialSummaryRepository;
import com.finmind.analytics.repository.ProcessedEventRepository;
import com.finmind.analytics.security.AnalyticsSecurityConfig;
import com.finmind.common.messaging.EventEnvelope;
import com.finmind.common.messaging.MessagingConstants;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AnalyticsProjectionsCacheAndApiIT {

    private static final RSAKey TEST_KEY;
    private static final HttpServer UPSTREAM_EXPENSE_STUB;
    private static final AtomicInteger PERIOD_SUMMARY_CALLS = new AtomicInteger(0);
    private static final AtomicBoolean SIMULATE_UPSTREAM_503 = new AtomicBoolean(false);
    private static final Map<String, String> USER_EXPENSE_AMOUNTS = new ConcurrentHashMap<>();
    private static final UUID FOOD_CAT = UUID.fromString("00000000-0000-4000-8000-000000000102");

    static {
        try {
            TEST_KEY = new RSAKeyGenerator(2048).keyID("m5-analytics-rs256").generate();
            UPSTREAM_EXPENSE_STUB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            UPSTREAM_EXPENSE_STUB.createContext("/internal/v1/expenses/period-summary", AnalyticsProjectionsCacheAndApiIT::handlePeriodSummary);
            UPSTREAM_EXPENSE_STUB.createContext("/internal/v1/expenses/category-breakdown", AnalyticsProjectionsCacheAndApiIT::handleCategoryBreakdown);
            UPSTREAM_EXPENSE_STUB.start();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @AfterAll
    static void stopStub() {
        UPSTREAM_EXPENSE_STUB.stop(0);
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("analytics_db")
            .withUsername("analytics_app")
            .withPassword("testpass");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:4.0-management-alpine");

    @DynamicPropertySource
    static void dynamicProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        registry.add(
                "finmind.analytics.clients.expense-base-url",
                () -> "http://127.0.0.1:" + UPSTREAM_EXPENSE_STUB.getAddress().getPort());
    }

    @TestConfiguration
    static class TestJwtConfig {
        @Bean
        @Primary
        JwtDecoder testJwtDecoder(AnalyticsPolicyProperties props) throws Exception {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TEST_KEY.toRSAPublicKey()).build();
            decoder.setJwtValidator(AnalyticsSecurityConfig.buildValidators(props));
            return decoder;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private DashboardProjectionRepository projectionRepository;

    @Autowired
    private PeriodFinancialSummaryRepository summaryRepository;

    @Autowired
    private CalculationRunRepository calculationRunRepository;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void verifiesPublicAndInternalAnalyticsRedisAnaNamespaceRabbitMqProjectionsOutOfOrderDlqAndFallback()
            throws Exception {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String tokenA = mintJwt(userA);
        String tokenB = mintJwt(userB);

        USER_EXPENSE_AMOUNTS.put(userA.toString(), "15000.0000");
        USER_EXPENSE_AMOUNTS.put(userB.toString(), "4200.0000");
        PERIOD_SUMMARY_CALLS.set(0);
        SIMULATE_UPSTREAM_503.set(false);

        // 1. First cash-flow call fetches upstream, persists period_financial_summaries, and caches under ana:dash:<userA>:*
        mockMvc.perform(get("/api/v1/dashboard/cash-flow")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("AVAILABLE"))
                .andExpect(jsonPath("$.totalsByCurrency[0].currency").value("INR"))
                .andExpect(jsonPath("$.totalsByCurrency[0].totalIncome").value("100000.0000"))
                .andExpect(jsonPath("$.totalsByCurrency[0].totalExpenses").value("15000.0000"))
                .andExpect(jsonPath("$.totalsByCurrency[0].netCashFlow").value("85000.0000"));

        assertThat(PERIOD_SUMMARY_CALLS.get()).isEqualTo(1);
        assertThat(summaryRepository.findByUserIdOrderByPeriodStartDesc(userA)).hasSize(1);

        // Second call hits Redis ana:* cache -> zero extra upstream HTTP calls
        mockMvc.perform(get("/api/v1/dashboard/cash-flow")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalsByCurrency[0].totalExpenses").value("15000.0000"));
        assertThat(PERIOD_SUMMARY_CALLS.get()).isEqualTo(1);

        // Verify userB cache isolation
        mockMvc.perform(get("/api/v1/dashboard/cash-flow")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalsByCurrency[0].totalExpenses").value("4200.0000"));

        Set<String> allRedisKeys = redisTemplate.keys("*");
        assertThat(allRedisKeys).isNotEmpty().allMatch(k -> k.startsWith("ana:"));

        // 2. Verify gated Savings (OQ-26), Partial Net Worth (BR-05, null totals), Allocation (M6), FX Lookup (OQ-12), Overview, Trends & MoM Comparison
        mockMvc.perform(get("/api/v1/dashboard/savings")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.savingsByCurrency").isEmpty())
                .andExpect(jsonPath("$.calculationDisclosure.pendingRuleRef").value("OQ-26"));

        mockMvc.perform(get("/api/v1/dashboard/net-worth")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.completenessStatus").value("PARTIAL"))
                .andExpect(jsonPath("$.totalAssets").isEmpty())
                .andExpect(jsonPath("$.totalLiabilities").isEmpty())
                .andExpect(jsonPath("$.netWorthAmount").isEmpty());

        mockMvc.perform(get("/api/v1/dashboard/allocation")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.totalValue").isEmpty())
                .andExpect(jsonPath("$.buckets").isEmpty());

        mockMvc.perform(get("/api/v1/analytics/fx-rates")
                        .param("baseCurrency", "USD")
                        .param("quoteCurrency", "INR")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fxStatus").value("FX_UNAVAILABLE_PER_CURRENCY_ONLY"))
                .andExpect(jsonPath("$.rate").isEmpty());

        mockMvc.perform(get("/api/v1/dashboard/overview")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("PARTIAL"))
                .andExpect(jsonPath("$.isPartial").value(true))
                .andExpect(jsonPath("$.cashFlowWidget.totalsByCurrency[0].netCashFlow").value("85000.0000"))
                .andExpect(jsonPath("$.portfolioWidget.dataStatus").value("UNAVAILABLE"));

        mockMvc.perform(get("/api/v1/analytics/spending-comparison")
                        .param("currentPeriodYm", "2026-11")
                        .param("baselinePeriodYm", "2026-10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("AVAILABLE"))
                .andExpect(jsonPath("$.currencyComparisons[0].currentTotal").value("15000.0000"))
                .andExpect(jsonPath("$.currencyComparisons[0].baselineTotal").value("10000.0000"))
                .andExpect(jsonPath("$.currencyComparisons[0].absoluteDelta").value("5000.0000"))
                .andExpect(jsonPath("$.currencyComparisons[0].percentageDelta").value("50.0000"));

        mockMvc.perform(get("/api/v1/dashboard/trends")
                        .param("fromDate", "2026-10-01")
                        .param("toDate", "2026-11-30")
                        .param("granularity", "MONTHLY")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cashFlowSeries.length()").value(2));

        // > 24 months trend window rejected with 400 INVALID_DATE_RANGE
        mockMvc.perform(get("/api/v1/dashboard/trends")
                        .param("fromDate", "2023-01-01")
                        .param("toDate", "2026-11-30")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_DATE_RANGE"));

        // 3. Internal calculation endpoints persist calculation_runs and return calculationRunId
        mockMvc.perform(get("/internal/v1/analytics/calculations/cash-flow")
                        .param("fromDate", "2026-11-01")
                        .param("toDate", "2026-11-30")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculationRunId").isNotEmpty());

        mockMvc.perform(get("/internal/v1/analytics/calculations/period-comparison")
                        .param("currentPeriodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculationRunId").isNotEmpty());

        mockMvc.perform(get("/internal/v1/analytics/calculations/savings-rate")
                        .param("fromDate", "2026-11-01")
                        .param("toDate", "2026-11-30")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculationRunId").isNotEmpty())
                .andExpect(jsonPath("$.dataStatus").value("UNAVAILABLE"));

        assertThat(calculationRunRepository.findByUserIdOrderByCreatedAtDesc(userA)).hasSize(3);

        // 4. Publish RabbitMQ expense.transactions.changed.v1 (T2), verify Redis eviction, projection watermark, duplicate idempotency, and out-of-order guard (T1 < T2)
        USER_EXPENSE_AMOUNTS.put(userA.toString(), "19500.0000");
        Instant t2 = Instant.now().plusSeconds(30).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        UUID eventIdT2 = UUID.randomUUID();
        publishExpenseChangedEvent(eventIdT2, userA, t2, "IMPORT_BATCH_COMMITTED", UUID.randomUUID(), 4);

        awaitProcessedEvent(eventIdT2);

        // userA Redis cache keys evicted while userB remains cached
        assertThat(redisTemplate.keys("ana:dash:" + userA + ":*")).isEmpty();
        assertThat(redisTemplate.keys("ana:dash:" + userB + ":*")).isNotEmpty();

        var projAfterT2 = projectionRepository
                .findByUserIdAndPeriodKeyAndReportingCurrency(userA, "2026-11", "INR")
                .orElseThrow();
        assertThat(projAfterT2.getExpenseAsOf()).isEqualTo(t2);

        // Duplicate delivery of eventIdT2 is idempotently ACKed
        publishExpenseChangedEvent(eventIdT2, userA, t2, "IMPORT_BATCH_COMMITTED", UUID.randomUUID(), 4);

        // Out-of-order older event (T1 < T2) is recorded in processed_events without regressing expense_as_of
        Instant t1 = t2.minusSeconds(120);
        UUID eventIdT1 = UUID.randomUUID();
        publishExpenseChangedEvent(eventIdT1, userA, t1, "TRANSACTION_UPDATED", null, 1);
        awaitProcessedEvent(eventIdT1);

        var projAfterT1 = projectionRepository
                .findByUserIdAndPeriodKeyAndReportingCurrency(userA, "2026-11", "INR")
                .orElseThrow();
        assertThat(projAfterT1.getExpenseAsOf()).isEqualTo(t2);

        // Next read fetches updated 19500.0000 from upstream!
        mockMvc.perform(get("/api/v1/dashboard/cash-flow")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalsByCurrency[0].totalExpenses").value("19500.0000"))
                .andExpect(jsonPath("$.totalsByCurrency[0].netCashFlow").value("80500.0000"));

        // 5. Malformed schema-violating message routes directly to dlq.analytics.expense-changed
        Message poison = MessageBuilder.withBody("{\"eventType\":\"expense.transactions.changed.v1\",\"bad\":true}"
                        .getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .build();
        rabbitTemplate.send(
                MessagingConstants.EVENTS_EXCHANGE, RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1, poison);

        Message dlqMsg = rabbitTemplate.receive(RabbitFoundationConfig.DLQ_EXPENSE_CHANGED, 5_000L);
        assertThat(dlqMsg).isNotNull();

        // 6. Upstream expense-service 503 outage degrades safely to UNAVAILABLE + failedSources=["expenses"]
        redisTemplate.unlink(redisTemplate.keys("ana:dash:" + userA + ":*"));
        SIMULATE_UPSTREAM_503.set(true);
        mockMvc.perform(get("/api/v1/dashboard/overview")
                        .param("periodYm", "2026-09")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.failedSources[0]").value("expenses"))
                .andExpect(jsonPath("$.cashFlowWidget.dataStatus").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.cashFlowWidget.totalsByCurrency").isEmpty());
    }

    private void publishExpenseChangedEvent(
            UUID eventId, UUID userId, Instant occurredAt, String changeType, UUID importBatchId, int count) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("changeType", changeType);
        payload.put("affectedPeriodsYm", List.of("2026-11"));
        payload.put("affectedCurrencies", List.of("INR"));
        payload.put("importBatchId", importBatchId != null ? importBatchId.toString() : null);
        payload.put("changedRowCount", count);

        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId,
                RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1,
                "v1",
                occurredAt,
                "expense-service",
                importBatchId != null ? "IMPORT_BATCH" : "TRANSACTION",
                UUID.randomUUID(),
                userId,
                UUID.randomUUID(),
                null,
                null,
                payload);
        Message msg = MessageBuilder.withBody(jsonMapper.writeValueAsString(envelope).getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .build();
        rabbitTemplate.send(
                MessagingConstants.EVENTS_EXCHANGE, RabbitFoundationConfig.RK_EXPENSE_TRANSACTIONS_CHANGED_V1, msg);
    }

    private void awaitProcessedEvent(UUID eventId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000L;
        while (System.currentTimeMillis() < deadline) {
            if (processedEventRepository.existsById(eventId)) {
                return;
            }
            Thread.sleep(100L);
        }
        assertThat(processedEventRepository.existsById(eventId)).isTrue();
    }

    private static void handlePeriodSummary(HttpExchange exchange) throws IOException {
        if (SIMULATE_UPSTREAM_503.get()) {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
            return;
        }
        PERIOD_SUMMARY_CALLS.incrementAndGet();
        String sub = extractSubjectFromBearer(exchange.getRequestHeaders().getFirst("Authorization"));
        String exp = USER_EXPENSE_AMOUNTS.getOrDefault(sub, "10000.0000");
        String net = new java.math.BigDecimal("100000.0000")
                .subtract(new java.math.BigDecimal(exp))
                .setScale(4, java.math.RoundingMode.HALF_UP)
                .toPlainString();
        String json = """
                {
                  "dataStatus": "AVAILABLE",
                  "periodStart": "2026-11-01",
                  "periodEnd": "2026-11-30",
                  "isPeriodComplete": true,
                  "coverageDisclosure": null,
                  "currencyBreakdowns": [
                    {
                      "currency": "INR",
                      "totalIncome": "100000.0000",
                      "totalExpenses": "%s",
                      "totalRefunds": "0.0000",
                      "totalTransfers": "5000.0000",
                      "totalInvestmentContributions": "10000.0000",
                      "netCashFlow": "%s",
                      "transactionCount": 5
                    }
                  ],
                  "calculationDisclosure": {
                    "formulaVersion": "CASHFLOW_INCOME_MINUS_EXPENSE_V1",
                    "formulaStatus": "PROVISIONAL_PENDING_PO_APPROVAL",
                    "includedTypes": ["INCOME", "EXPENSE"],
                    "excludedTypes": ["REFUND", "TRANSFER", "INVESTMENT_CONTRIBUTION"],
                    "pendingRuleRef": "OQ-26",
                    "isPeriodComplete": true,
                    "coverageDisclosure": null
                  }
                }
                """.formatted(exp, net);
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void handleCategoryBreakdown(HttpExchange exchange) throws IOException {
        if (SIMULATE_UPSTREAM_503.get()) {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
            return;
        }
        String query = exchange.getRequestURI().getQuery();
        String sub = extractSubjectFromBearer(exchange.getRequestHeaders().getFirst("Authorization"));
        String amt = (query != null && query.contains("2026-10-01"))
                ? "10000.0000"
                : USER_EXPENSE_AMOUNTS.getOrDefault(sub, "15000.0000");
        String json = """
                {
                  "dataStatus": "AVAILABLE",
                  "periodStart": "2026-11-01",
                  "periodEnd": "2026-11-30",
                  "isPeriodComplete": true,
                  "coverageDisclosure": null,
                  "txType": "EXPENSE",
                  "currencyGroups": [
                    {
                      "currency": "INR",
                      "totalAmount": "%s",
                      "categories": [
                        {
                          "categoryId": "%s",
                          "categoryName": "Food",
                          "amount": "%s",
                          "sharePct": "100.0000",
                          "transactionCount": 3
                        }
                      ]
                    }
                  ]
                }
                """.formatted(amt, FOOD_CAT, amt);
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String extractSubjectFromBearer(String authHeader) {
        try {
            String raw = authHeader.replace("Bearer ", "").trim();
            return SignedJWT.parse(raw).getJWTClaimsSet().getSubject();
        } catch (Exception ex) {
            return "";
        }
    }

    private static String mintJwt(UUID userId) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("https://api.finmind.app")
                .audience(List.of("finmind-api"))
                .subject(userId.toString())
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .build();
        SignedJWT signedJWT = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(TEST_KEY.getKeyID()).build(), claims);
        signedJWT.sign(new RSASSASigner(TEST_KEY));
        return signedJWT.serialize();
    }
}
