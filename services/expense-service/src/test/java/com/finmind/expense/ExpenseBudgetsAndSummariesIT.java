package com.finmind.expense;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.finmind.expense.config.ExpensePolicyProperties;
import com.finmind.expense.security.ExpenseSecurityConfig;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {
        "finmind.outbox.relay-enabled=false",
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ExpenseBudgetsAndSummariesIT {

    private static final RSAKey TEST_KEY;
    private static final String CAT_FOOD = "00000000-0000-4000-8000-000000000102";
    private static final String CAT_TRANSPORT = "00000000-0000-4000-8000-000000000103";
    private static final String CAT_SALARY = "00000000-0000-4000-8000-000000000201";
    private static final String CAT_TRANSFER = "00000000-0000-4000-8000-000000000301";
    private static final String CAT_SIP = "00000000-0000-4000-8000-000000000401";

    static {
        try {
            TEST_KEY = new RSAKeyGenerator(2048).keyID("m5-budgets-rs256").generate();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("expense_db")
            .withUsername("expense_app")
            .withPassword("testpass");

    @TestConfiguration
    static class TestJwtConfig {
        @Bean
        @Primary
        JwtDecoder testJwtDecoder(ExpensePolicyProperties props) throws Exception {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TEST_KEY.toRSAPublicKey()).build();
            decoder.setJwtValidator(ExpenseSecurityConfig.buildValidators(props));
            return decoder;
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void budgetLifecycleRolloverGateOptimisticLockingIdorAndDeterministicUtilization() throws Exception {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String tokenA = mintJwt(userA);
        String tokenB = mintJwt(userB);

        // 1. OQ-33 rollover gate rejects rolloverEnabled=true with 422 BUDGET_ROLLOVER_NOT_APPROVED
        mockMvc.perform(post("/api/v1/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"periodYm":"2026-11","limitAmount":"50000.00","currency":"INR","rolloverEnabled":true}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("BUDGET_ROLLOVER_NOT_APPROVED"));

        // 2. INCOME category cannot be assigned a spending budget
        mockMvc.perform(post("/api/v1/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryId":"%s","periodYm":"2026-11","limitAmount":"10000.00","currency":"INR"}
                                """.formatted(CAT_SALARY)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // 3. Create overall budget + Food budget (idempotent replay verified)
        UUID idemKey = UUID.randomUUID();
        MvcResult overallRes = mockMvc.perform(post("/api/v1/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"periodYm":"2026-11","limitAmount":"25000.00","currency":"INR","rolloverEnabled":false}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.ETAG, "W/\"0\""))
                .andExpect(jsonPath("$.limitAmount").value("25000.0000"))
                .andReturn();
        String overallId = jsonMapper.readTree(overallRes.getResponse().getContentAsString()).get("id").asString();

        // Idempotent replay returns exact same budget ID
        mockMvc.perform(post("/api/v1/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"periodYm":"2026-11","limitAmount":"25000.00","currency":"INR","rolloverEnabled":false}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(overallId));

        // Duplicate overall budget without idempotency key -> 409 DUPLICATE_RESOURCE
        mockMvc.perform(post("/api/v1/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"periodYm":"2026-11","limitAmount":"30000.00","currency":"INR"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_RESOURCE"));

        // Create Food category budget (10,000 INR)
        MvcResult foodBudgetRes = mockMvc.perform(post("/api/v1/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryId":"%s","periodYm":"2026-11","limitAmount":"10000.00","currency":"INR"}
                                """.formatted(CAT_FOOD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryName").value("Food"))
                .andReturn();
        String foodBudgetId = jsonMapper.readTree(foodBudgetRes.getResponse().getContentAsString()).get("id").asString();

        // Duplicate category budget -> 409
        mockMvc.perform(post("/api/v1/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryId":"%s","periodYm":"2026-11","limitAmount":"12000.00","currency":"INR"}
                                """.formatted(CAT_FOOD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_RESOURCE"));

        // 4. Optimistic locking on PATCH + cross-user IDOR isolation (userB -> 404)
        mockMvc.perform(patch("/api/v1/budgets/" + foodBudgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"limitAmount":"99999.00"}
                                """))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/budgets/" + foodBudgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header(HttpHeaders.IF_MATCH, "W/\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"limitAmount":"12000.00"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "W/\"1\""))
                .andExpect(jsonPath("$.limitAmount").value("12000.0000"));

        mockMvc.perform(patch("/api/v1/budgets/" + foodBudgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header(HttpHeaders.IF_MATCH, "W/\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"limitAmount":"15000.00"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("OPTIMISTIC_LOCK_CONFLICT"));

        // 5. Record all 5 DEC-13 transaction types + a USD expense to verify currency & type isolation
        createTx(tokenA, "INCOME", "100000.00", "INR", "2026-11-01", CAT_SALARY, "Employer Payroll");
        createTx(tokenA, "EXPENSE", "8500.50", "INR", "2026-11-05", CAT_FOOD, "Groceries");
        createTx(tokenA, "EXPENSE", "4500.00", "INR", "2026-11-12", CAT_FOOD, "Dining Out");
        createTx(tokenA, "EXPENSE", "2000.00", "INR", "2026-11-15", CAT_TRANSPORT, "Metro Card");
        createTx(tokenA, "EXPENSE", "120.00", "USD", "2026-11-16", CAT_FOOD, "US SaaS Tool");
        createTx(tokenA, "REFUND", "500.50", "INR", "2026-11-18", CAT_FOOD, "Grocery Refund");
        createTx(tokenA, "TRANSFER", "15000.00", "INR", "2026-11-20", CAT_TRANSFER, "Self Transfer");
        createTx(tokenA, "INVESTMENT_CONTRIBUTION", "20000.00", "INR", "2026-11-22", CAT_SIP, "Nifty 50 SIP");

        // 6. Verify deterministic budget status:
        // Food INR spend = 8500.50 + 4500.00 = 13000.5000 (exceeds 12000.0000 -> remaining -1000.5000, pct 108.3375%, overBudget=true; USD 120 & Refund 500.50 NOT mixed!)
        // Overall INR spend = 13000.50 + 2000.00 = 15000.5000 (limit 25000.0000 -> remaining 9999.5000, pct 60.0020%, overBudget=false; TRANSFER/SIP/INCOME excluded!)
        mockMvc.perform(get("/api/v1/budgets/status")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodYm").value("2026-11"))
                .andExpect(jsonPath("$.isPeriodComplete").value(true))
                .andExpect(jsonPath("$.overallBudget.spentAmount").value("15000.5000"))
                .andExpect(jsonPath("$.overallBudget.remainingAmount").value("9999.5000"))
                .andExpect(jsonPath("$.overallBudget.utilizationPct").value("60.0020"))
                .andExpect(jsonPath("$.overallBudget.isOverBudget").value(false))
                .andExpect(jsonPath("$.categoryBudgets[0].categoryName").value("Food"))
                .andExpect(jsonPath("$.categoryBudgets[0].spentAmount").value("13000.5000"))
                .andExpect(jsonPath("$.categoryBudgets[0].remainingAmount").value("-1000.5000"))
                .andExpect(jsonPath("$.categoryBudgets[0].utilizationPct").value("108.3375"))
                .andExpect(jsonPath("$.categoryBudgets[0].isOverBudget").value(true));

        // 7. Verify 5-type summary separates INR & USD and discloses provisional OQ-26 rule
        mockMvc.perform(get("/api/v1/expenses/summary")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("AVAILABLE"))
                .andExpect(jsonPath("$.currencyBreakdowns.length()").value(2))
                .andExpect(jsonPath("$.currencyBreakdowns[0].currency").value("INR"))
                .andExpect(jsonPath("$.currencyBreakdowns[0].totalIncome").value("100000.0000"))
                .andExpect(jsonPath("$.currencyBreakdowns[0].totalExpenses").value("15000.5000"))
                .andExpect(jsonPath("$.currencyBreakdowns[0].totalRefunds").value("500.5000"))
                .andExpect(jsonPath("$.currencyBreakdowns[0].totalTransfers").value("15000.0000"))
                .andExpect(jsonPath("$.currencyBreakdowns[0].totalInvestmentContributions").value("20000.0000"))
                .andExpect(jsonPath("$.currencyBreakdowns[0].netCashFlow").value("84999.5000"))
                .andExpect(jsonPath("$.currencyBreakdowns[1].currency").value("USD"))
                .andExpect(jsonPath("$.currencyBreakdowns[1].totalExpenses").value("120.0000"))
                .andExpect(jsonPath("$.currencyBreakdowns[1].netCashFlow").value("-120.0000"))
                .andExpect(jsonPath("$.calculationDisclosure.pendingRuleRef").value("OQ-26"));

        // 8. Verify category breakdown & sharePct
        mockMvc.perform(get("/api/v1/expenses/breakdown")
                        .param("periodYm", "2026-11")
                        .param("txType", "EXPENSE")
                        .param("currency", "INR")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currencyGroups[0].currency").value("INR"))
                .andExpect(jsonPath("$.currencyGroups[0].totalAmount").value("15000.5000"))
                .andExpect(jsonPath("$.currencyGroups[0].categories[0].categoryName").value("Food"))
                .andExpect(jsonPath("$.currencyGroups[0].categories[0].amount").value("13000.5000"))
                .andExpect(jsonPath("$.currencyGroups[0].categories[0].sharePct").value("86.6671"))
                .andExpect(jsonPath("$.currencyGroups[0].categories[1].categoryName").value("Transport"))
                .andExpect(jsonPath("$.currencyGroups[0].categories[1].sharePct").value("13.3329"));

        // 9. Verify all 4 internal read-only endpoints + bounded limit truncation + userB isolation
        mockMvc.perform(get("/internal/v1/expenses/period-summary")
                        .param("fromDate", "2026-11-01")
                        .param("toDate", "2026-11-30")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currencyBreakdowns[0].netCashFlow").value("84999.5000"));

        mockMvc.perform(get("/internal/v1/expenses/category-breakdown")
                        .param("fromDate", "2026-11-01")
                        .param("toDate", "2026-11-30")
                        .param("txType", "INCOME")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currencyGroups[0].categories[0].categoryName").value("Salary"))
                .andExpect(jsonPath("$.currencyGroups[0].categories[0].sharePct").value("100.0000"));

        mockMvc.perform(get("/internal/v1/expenses/budget-status")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryBudgets[0].isOverBudget").value(true));

        mockMvc.perform(get("/internal/v1/expenses/transactions")
                        .param("fromDate", "2026-11-01")
                        .param("toDate", "2026-11-30")
                        .param("limit", "3")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.truncated").value(true));

        // Limit > 50 rejected on internal endpoint
        mockMvc.perform(get("/internal/v1/expenses/transactions")
                        .param("fromDate", "2026-11-01")
                        .param("toDate", "2026-11-30")
                        .param("limit", "51")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isBadRequest());

        // User B sees EMPTY summary and zero budgets
        mockMvc.perform(get("/api/v1/expenses/summary")
                        .param("periodYm", "2026-11")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataStatus").value("EMPTY"))
                .andExpect(jsonPath("$.currencyBreakdowns").isEmpty());

        // Soft-delete Food budget and verify re-creation succeeds
        mockMvc.perform(delete("/api/v1/budgets/" + foodBudgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"categoryId":"%s","periodYm":"2026-11","limitAmount":"14000.00","currency":"INR"}
                                """.formatted(CAT_FOOD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.limitAmount").value("14000.0000"));
    }

    private void createTx(
            String token, String type, String amount, String currency, String date, String catId, String merchant)
            throws Exception {
        mockMvc.perform(post("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "txType": "%s",
                                  "amount": "%s",
                                  "currency": "%s",
                                  "transactionDate": "%s",
                                  "categoryId": "%s",
                                  "merchant": "%s"
                                }
                                """.formatted(type, amount, currency, date, catId, merchant)))
                .andExpect(status().isCreated());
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
