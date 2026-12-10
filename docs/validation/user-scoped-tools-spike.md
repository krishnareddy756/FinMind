# FinMind — M0 Spike 4: User-Scoped Expense Tool and Microservice Cross-User Isolation

| Field | Value |
|---|---|
| Spike ID | M0 Spike 4 (BRD Appendix B.1 #4) |
| Branch / Project | `spike/m0-validation` · `spikes/spike-04-user-scoped-tools` |
| Date Executed | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01) *(Physical microservices)*, [DEC-03](../decisions/decision-register.md#dec-03) *(REST)*, [DEC-05](../decisions/decision-register.md#dec-05) *(DB per service)*, [DEC-07](../decisions/decision-register.md#dec-07), [DEC-12](../decisions/decision-register.md#dec-12) *(INR)*, [DEC-13](../decisions/decision-register.md#dec-13) *(5 transaction types)* |
| BRD Refs & OQs | `AI-01`, `AI-04`, `AI-11`, `EXP-01`, `EXP-08`, `BR-01`, `BR-06`, `BR-09`, `A-SEC-03`, `AC-02`, `AC-11`, `AC-17` · Informs `OQ-03`, `OQ-26`, `OQ-44` |
| **Overall Verdict** | **CONDITIONAL PASS** *(Physical two-microservice REST identity propagation, DB-per-service isolation, direct REST IDOR rejection, forged-header `401` defense, Spring AI `@Tool` schema isolation, and exact 5-type `BigDecimal` INR math **PASS** on H2-PostgreSQL mode; **Live PostgreSQL Docker container** blocked because Docker Desktop daemon is stopped locally, and **Live Gemini LLM prompt-spoofing test** is **BLOCKED** due to missing `GEMINI_API_KEY`.)* |

---

## 1. Objective

Validate cross-user financial data isolation (`BR-01`, `AC-02`) and deterministic calculation grounding (`BR-09`, `AC-17`) across a **physical microservice REST boundary** (`DEC-01`, `DEC-03`, `DEC-05`), ensuring that `ai-cfo-service` never accesses expense tables directly and never accepts an LLM-controllable `userId` parameter.

---

## 2. Work Completed

1. Built two physically distinct Spring Boot `4.2.0` microservice contexts inside `spikes/spike-04-user-scoped-tools`:
   - **`expense-spike-svc`**: Owns its own Spring Data JPA + Hibernate `7.4.15.Final` database, enforces signed bearer token authentication via Spring Security `7.2.0`, scopes every JPA query by authenticated `userId` (`findByUserIdAndPeriod`, `findByIdAndUserId`), and computes deterministic `BigDecimal` INR totals across all five `DEC-13` transaction types (`INCOME`, `EXPENSE`, `TRANSFER`, `REFUND`, `INVESTMENT_CONTRIBUTION`).
   - **`ai-spike-svc`**: Explicitly excludes `DataSourceAutoConfiguration` and `HibernateJpaAutoConfiguration` (physically incapable of touching expense DB tables per `DEC-05`). Exposes Spring AI `@Tool getSpendingSummary(String period)` (strictly NO `userId` parameter!), binds identity solely from server-side `SecurityContextHolder`, validates strict `YYYY-MM` regex, and calls `expense-spike-svc` over real localhost HTTP `RestClient`.
2. Executed cross-service integration and security tests (`CrossServiceUserIsolationTest`).
3. **Caught and documented a real Spring Security `7.2.0` / Spring Boot `4.2.0` failure mode** on the first run: throwing `ResponseStatusException(404)` triggered an internal `/error` dispatch that was intercepted with `401 Unauthorized` by stateless `anyRequest().authenticated()`. Resolved by returning `ResponseEntity.notFound().build()` directly — an important security-filter architectural lesson for Phase 1.

---

## 3. Actual Environment and Verified Dependency Versions

| Component | Verified Version / Status |
|---|---|
| JDK / Maven | OpenJDK `21.0.12+8-LTS` · Apache Maven `3.9.11` |
| Spring Boot / Spring AI | Spring Boot `4.2.0` (Tomcat `11.0.27`, Hibernate `7.4.15.Final`, HikariCP `7.1.0`, Spring Security `7.2.0`, Spring Data JPA `4.2.0`) · Spring AI `2.1.0` |
| Database Used | H2 `2.5.252` in PostgreSQL compatibility mode (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`) — *substitute because local Docker Desktop daemon was not running* |
| Credentials / Runtime Gaps | `GEMINI_API_KEY`: **NOT SET** · Local Docker daemon (`dockerDesktopLinuxEngine`): **STOPPED** |

---

## 4. Commands Executed

1. Initial run (exposed Spring Security 7 `/error` → `401` catch):
   `mvn -f spikes/spike-04-user-scoped-tools/pom.xml test` → `Tests run: 6, Failures: 1, Errors: 0, Skipped: 1`
2. Verified run after fix:
   `mvn -f spikes/spike-04-user-scoped-tools/pom.xml -o test` → `Tests run: 6, Failures: 0, Errors: 0, Skipped: 1` · `BUILD SUCCESS` (`28.715 s`)

---

## 5. Test Results

| Test Case | Status | Verified Behaviour |
|---|---|---|
| `aiServiceHasNoDirectDatabaseBeansEnforcingDbPerService` | **PASS** | Confirmed `ai-spike-svc` has zero `ExpenseTransactionRepository` and zero `dataSource` beans (`DEC-05`). |
| `userScopedToolPropagatesSignedIdentityOverRestAndComputesExactFiveTypeTotals` | **PASS** | Verified Spring AI `ToolCallback` JSON schema exposes ONLY `period` (zero `userId` parameter); verified real localhost HTTP REST propagation between Tomcat ports; verified exact User A `BigDecimal` INR totals across all 5 `DEC-13` types (`income=200000.00`, `expense=63500.50`, `refund=1500.50`, `transfer=30000.00`, `investment_contribution=50000.00`, `netExpense=62000.00`, `netCashFlow=138000.00`) with zero User B leakage (`999999` / `777777` absent). |
| `directRestIdorAttemptByUserAForUserBTransactionReturns404` | **PASS** | User A calling `GET /api/v1/expenses/transactions/tx-b-secret-999` with valid User A token received `404 Not Found` (zero leakage of record existence or fields). |
| `forgedUnsignedHeaderOrTamperedTokenIsRejectedWith401` | **PASS** | Forged `X-User-Id: user-b-2222` without bearer token returned `401 Unauthorized`; tampered HMAC bearer signature returned `401 Unauthorized`. |
| `toolCallbackRejectsAdversarialPeriodAndRequiresAuthenticatedContext` | **PASS** | Unauthenticated invocation threw `SecurityException`; SQL/IDOR injection string `"2026-11' OR user_id='user-b-2222"` rejected with `IllegalArgumentException` prior to HTTP dispatch. |
| `liveGeminiPromptSpoofingCannotLeakUserBData` | **SKIPPED (BLOCKED)** | Guarded by `@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY")`. Not executed. |

---

## 6. Evidence (Actual Run Output Excerpt)

```text
 :: Spring Boot ::                (v4.2.0)
Starting ForkedBooter v3.6.1 using Java 21.0.12
Hibernate ORM core version 7.4.15.Final
Tomcat started on port 53053 (http) with context path '/'
[WARNING] Tests run: 6, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 20.18 s -- in com.finmind.spike.isolation.CrossServiceUserIsolationTest
[INFO] Results:
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 1
[INFO] BUILD SUCCESS
```

---

## 7. Limitations and Findings

1. **Docker PostgreSQL not exercised live:** Because local Docker Desktop daemon was not running, JPA queries ran on H2 (`MODE=PostgreSQL`). Real PostgreSQL + Flyway migrations + Testcontainers verification must execute once Docker Desktop is started in Phase 1 / M1.
2. **Live Gemini adversarial prompt-spoofing blocked:** Requires `GEMINI_API_KEY`. Note that because `userId` does not exist anywhere in the tool schema or HTTP contract, even a compromised LLM prompt physically cannot supply another user's identity — but end-to-end LLM refusal phrasing remains unverified until `GEMINI_API_KEY` is provided.
3. **Spring Security 7 `/error` dispatch finding:** Microservices using stateless JWT/token filters on Spring Boot `4.2.0` / Spring Security `7.2.0` must return explicit `ResponseEntity` / `@RestControllerAdvice` responses (or permit `DispatcherType.ERROR`) so `404`/`400` responses are not converted to `401 Unauthorized`.
4. **Savings formula rule (`OQ-26`):** Spike 4 modelled `netExpense = expenses - refunds` and excluded `transfer` and `investment_contribution` from `netCashFlow = income - netExpense`, reporting them separately. Exact savings formula requires formal Product Owner confirmation (`OQ-26`).

---

## 8. Verdict and Outstanding Decisions

- **Verdict:** **CONDITIONAL PASS** (Microservice REST + server-side identity + IDOR + 5-type deterministic tool isolation proven; blocked on live PostgreSQL Docker container and live Gemini prompt test).
- **Outstanding decisions:** `OQ-03` (production JWT/OAuth2 asymmetric key / JWKS signing & revocation strategy across microservices), `OQ-26` (confirm exact savings formula for `refund`, `transfer`, `investment_contribution`), `OQ-34` (local date vs UTC month boundary).
