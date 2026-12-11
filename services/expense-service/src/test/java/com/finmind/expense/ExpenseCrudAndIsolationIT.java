package com.finmind.expense;

import static org.assertj.core.api.Assertions.assertThat;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {
        "finmind.outbox.relay-enabled=false",
        "HEALTH_RABBIT_ENABLED=false",
        "HEALTH_REDIS_ENABLED=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ExpenseCrudAndIsolationIT {

    private static final RSAKey TEST_KEY;

    static {
        try {
            TEST_KEY = new RSAKeyGenerator(2048).keyID("m4-crud-rs256").generate();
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
    void supportsAllFiveTypesIdempotencyCursorPaginationOptimisticLockCategoriesExportAndCrossUserIsolation()
            throws Exception {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        String tokenA = mintJwt(userA);
        String tokenB = mintJwt(userB);

        UUID foodCat = UUID.fromString("00000000-0000-4000-8000-000000000102");
        UUID salaryCat = UUID.fromString("00000000-0000-4000-8000-000000000201");
        UUID transferCat = UUID.fromString("00000000-0000-4000-8000-000000000301");
        UUID sipCat = UUID.fromString("00000000-0000-4000-8000-000000000401");

        // 1. Custom category + system category immutability
        MvcResult customCatRes = mockMvc.perform(post("/api/v1/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pet Care\",\"categoryType\":\"EXPENSE\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Pet Care"))
                .andExpect(jsonPath("$.isSystem").value(false))
                .andReturn();
        String customCatId = jsonMapper.readTree(customCatRes.getResponse().getContentAsString())
                .path("id")
                .asString();

        mockMvc.perform(patch("/api/v1/categories/" + foodCat)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hacked\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("SYSTEM_CATEGORY_IMMUTABLE"));

        // 2. Create transactions across all 5 DEC-13 types + idempotent retry & conflict
        UUID idemKey = UUID.randomUUID();
        String expensePayload = """
                {
                  "txType": "EXPENSE",
                  "amount": "850.50",
                  "currency": "INR",
                  "transactionDate": "2026-11-10",
                  "categoryId": "%s",
                  "merchant": "=CMD|' /C calc'!A0",
                  "note": "Vet visit"
                }
                """.formatted(customCatId);

        MvcResult expRes = mockMvc.perform(post("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expensePayload))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.ETAG, "W/\"0\""))
                .andExpect(jsonPath("$.amount").value("850.5000"))
                .andExpect(jsonPath("$.sourceType").value("MANUAL"))
                .andReturn();
        String expenseTxId = jsonMapper.readTree(expRes.getResponse().getContentAsString())
                .path("id")
                .asString();

        // Same Idempotency-Key + same payload returns identical transaction ID
        mockMvc.perform(post("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expensePayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(expenseTxId));

        // Same Idempotency-Key + mutated payload returns 409 IDEMPOTENCY_KEY_CONFLICT
        mockMvc.perform(post("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", idemKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expensePayload.replace("850.50", "999.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_CONFLICT"));

        // Remaining 4 DEC-13 types: INCOME, TRANSFER, REFUND (linked to expenseTxId), INVESTMENT_CONTRIBUTION
        createTx(tokenA, "INCOME", "125000.00", "2026-11-01", salaryCat.toString(), "Employer Payroll", null, null);
        createTx(tokenA, "TRANSFER", "10000.00", "2026-11-05", transferCat.toString(), "Savings Sweep", null, null);
        createTx(tokenA, "REFUND", "150.50", "2026-11-12", customCatId, "Vet Partial Refund", expenseTxId, null);
        createTx(
                tokenA,
                "INVESTMENT_CONTRIBUTION",
                "25000.00",
                "2026-11-15",
                sipCat.toString(),
                "Nifty 50 SIP",
                null,
                "NIFTY50-SIP");

        // 3. Cross-user IDOR isolation: User B cannot view, update, or delete User A's transaction or category
        mockMvc.perform(get("/api/v1/transactions/" + expenseTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(patch("/api/v1/transactions/" + expenseTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"IDOR attempt\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/transactions/" + expenseTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        // 4. Cursor pagination + sort & filter for User A
        MvcResult page1 = mockMvc.perform(get("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .param("limit", "2")
                        .param("sort", "transactionDate:desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.page.hasMore").value(true))
                .andReturn();
        JsonNode p1Json = jsonMapper.readTree(page1.getResponse().getContentAsString());
        String cursor = p1Json.path("page").path("nextCursor").asString();

        mockMvc.perform(get("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .param("limit", "5")
                        .param("sort", "transactionDate:desc")
                        .param("cursor", cursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.page.hasMore").value(false));

        // 5. Optimistic locking via If-Match
        mockMvc.perform(patch("/api/v1/transactions/" + expenseTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header(HttpHeaders.IF_MATCH, "W/\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Updated vet visit\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "W/\"1\""))
                .andExpect(jsonPath("$.version").value(1));

        mockMvc.perform(patch("/api/v1/transactions/" + expenseTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header(HttpHeaders.IF_MATCH, "W/\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Stale write\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("OPTIMISTIC_LOCK_CONFLICT"));

        // 6. Category delete protection (422 CATEGORY_IN_USE) & atomic reassignment
        mockMvc.perform(delete("/api/v1/categories/" + customCatId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CATEGORY_IN_USE"));

        mockMvc.perform(delete("/api/v1/categories/" + customCatId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .param("reassignToCategoryId", foodCat.toString()))
                .andExpect(status().isNoContent());

        // 7. Formula-injection safe CSV export
        MvcResult exportRes = mockMvc.perform(get("/api/v1/transactions/export")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .param("format", "CSV"))
                .andExpect(status().isOk())
                .andReturn();
        String csvBody = exportRes.getResponse().getContentAsString();
        assertThat(csvBody).contains("'=CMD|' /C calc'!A0");

        // 8. Soft-delete removes transaction from active queries
        mockMvc.perform(delete("/api/v1/transactions/" + expenseTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/transactions/" + expenseTxId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isNotFound());
    }

    private void createTx(
            String token,
            String txType,
            String amount,
            String date,
            String categoryId,
            String merchant,
            String relatedId,
            String symbolRef)
            throws Exception {
        String payload = """
                {
                  "txType": "%s",
                  "amount": "%s",
                  "currency": "INR",
                  "transactionDate": "%s",
                  "categoryId": "%s",
                  "merchant": "%s",
                  "relatedTransactionId": %s,
                  "investmentSymbolRef": %s
                }
                """.formatted(
                txType,
                amount,
                date,
                categoryId,
                merchant,
                relatedId == null ? "null" : "\"" + relatedId + "\"",
                symbolRef == null ? "null" : "\"" + symbolRef + "\"");
        mockMvc.perform(post("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated());
    }

    private static String mintJwt(UUID userId) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer("https://api.finmind.app")
                .audience(List.of("finmind-api"))
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(900)))
                .jwtID(UUID.randomUUID().toString())
                .claim("email_verified", true)
                .build();
        SignedJWT signed = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(TEST_KEY.getKeyID()).build(), claims);
        signed.sign(new RSASSASigner(TEST_KEY));
        return signed.serialize();
    }
}
