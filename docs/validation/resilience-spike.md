# FinMind — M0 Spike 6: Resilience, Failure Modes and Prompt-Injection Security

| Field | Value |
|---|---|
| Spike ID | M0 Spike 6 (BRD Appendix B.1 #6) |
| Branch / Project | `spike/m0-validation` · `spikes/spike-06-resilience-security` |
| Date Executed | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [DEC-03](../decisions/decision-register.md#dec-03), [DEC-07](../decisions/decision-register.md#dec-07), [DEC-09](../decisions/decision-register.md#dec-09), [DEC-11](../decisions/decision-register.md#dec-11) |
| BRD Refs & OQs | `AI-15`, `AI-16`, `MCP-05`, `BR-02`, `BR-12`, `BR-13`, `BR-16`, `A-ERR-01`–`A-ERR-11`, `A-MCS-04`, `A-MCS-05`, `A-SEC-19`–`A-SEC-23`, `A-AIR-08`, `AC-06`, `AC-13`, `AC-15`, `AC-16`, `PAC-14`, `PAC-16`, `PAC-18` |
| **Overall Verdict** | **CONDITIONAL PASS** *(Timeout, bounded retry, circuit-breaker opening/short-circuiting, malformed & oversized payload guards, stale-cache fallback, AI/provider outage isolation of manual expenses, tool allowlist/turn caps, untrusted-data delimiting, and deterministic output policy guards **PASS** live against WireMock fault injection on Spring Boot `4.2.0` + Resilience4j `2.3.0`; **Live Gemini adversarial prompt-injection evaluation** remains **BLOCKED** due to missing `GEMINI_API_KEY`.)* |

> [!NOTE]
> **Fault-Injection Harness Clarification:** WireMock `3.13.0` is used strictly as a deterministic local HTTP fault-injection harness to inject delays, truncated JSON, corrupt fields, oversized bodies, and HTTP `503` outages. It is **not** evidence of live INDmoney, News, or Gemini provider availability.

---

## 1. Objective

Validate FinMind's resilience, error-isolation, payload-validation, execution-cap, and prompt-injection defenses under provider hangs, malformed/oversized MCP payloads, stale data, AI service outages, and adversarial untrusted external text (`BR-16`, `MCP-05`, `AI-15`, `AI-16`, `A-SEC-21`).

---

## 2. Work Completed

1. Built isolated Spring Boot `4.2.0` + Resilience4j `2.3.0` + WireMock `3.13.0` project `spikes/spike-06-resilience-security`:
   - `ResilientPortfolioGateway`: Composes Resilience4j `TimeLimiter` (`400ms` test budget), bounded `Retry` (`maxAttempts=2`), `CircuitBreaker` (`slidingWindowSize=3`, `failureRateThreshold=50%`), `64 KB` response-size cap (`A-MCS-05`), Jackson 3 (`tools.jackson.databind.ObjectMapper`) strict schema & numeric validation (`A-MCS-04`), stale cache fallback (`A-ERR-01`), and safe correlation-ID error envelopes (`A-ERR-11`).
   - `PromptInjectionAndToolGuard`: Enforces untrusted-data XML delimiter wrapping with closing-tag neutralization (`A-AIR-08`, `A-SEC-21`), strict read-only tool allowlisting (`BR-02`, `A-SEC-23`), max tool calls per turn cap (`AI-16`), and output policy validation catching directive trade advice (`BR-13`) and API-key/Bearer leak patterns (`AC-15`).
   - `ResilienceSpikeApplication`: Exposes decoupled `/api/v1/expenses/manual-summary` (zero runtime external dependencies per `BR-16`) alongside `/api/v1/ai/ask` (graceful `503` with correlation ID when upstream AI fails).
2. Executed all 6 test scenarios (`T6.1`–`T6.6`) in `ResilienceAndSecuritySpikeTest`.

---

## 3. Actual Environment and Verified Dependency Versions

| Component | Verified Version |
|---|---|
| JDK / Maven | OpenJDK `21.0.12+8-LTS` · Apache Maven `3.9.11` |
| Spring Boot / Spring AI | Spring Boot `4.2.0` (Tomcat `11.0.27`, Jackson 3 `tools.jackson.core:3.1.8`) · Spring AI `2.1.0` |
| Resilience4j (core Java modules) | `resilience4j-circuitbreaker:2.3.0`, `resilience4j-retry:2.3.0`, `resilience4j-timelimiter:2.3.0` *(Confirmed clean compatibility with Spring Boot `4.2.0` + Java 21 without Spring Boot 3 auto-config coupling!)* |
| Fault-Injection Harness | `org.wiremock:wiremock-standalone:3.13.0` (test scope) |
| Credentials | `GEMINI_API_KEY`: **NOT SET** |

---

## 4. Commands Executed

- `mvn -f spikes/spike-06-resilience-security/pom.xml test` → `Tests run: 6, Failures: 0, Errors: 0, Skipped: 1` · `BUILD SUCCESS` (`32.825 s`, test class elapsed `12.47 s`)

---

## 5. Test Results

| Test Case | Status | Verified Behaviour |
|---|---|---|
| `t61_timeoutBoundedRetryAndCircuitBreakerTripWithoutHanging` | **PASS** | WireMock `4000ms` hang intercepted cleanly by `400ms` `TimeLimiter` + 1 bounded retry; after 3 failures `CircuitBreaker` transitioned to `OPEN` and 4th call short-circuited in `< 150ms`; returned `partial=true`, `dataFreshness="UNAVAILABLE"`, `totalValue=null`, `failedSources=["portfolio"]`, UUID `correlationId`, zero stack-trace leakage (`MCP-05`, `A-ERR-09`, `A-ERR-11`, `AC-13`). |
| `t62_malformedAndOversizedPayloadsInterceptedSafelyWithCorrelationId` | **PASS** | Truncated JSON, non-numeric `"NaN_CORRUPT"` value, and `> 65,536 byte` oversized payload all intercepted safely before reaching domain/AI logic; controlled `UNAVAILABLE` envelope with `correlationId` and zero internal exception names (`A-MCS-04`, `A-MCS-05`, `A-ERR-10`). |
| `t63_staleCachedPortfolioReturnedWithExplicitStaleLabelOnProviderOutage` | **PASS** | On WireMock `HTTP 503`, gateway served cached `500000.00 INR` snapshot explicitly labelled `stale=true`, `partial=true`, `dataFreshness="STALE"`, preserving the original 48-hour-old `retrievedAt` timestamp (`A-ERR-01`, `AC-06`). |
| `t64_aiOutageDoesNotDegradeManualExpenseEndpoint` | **PASS** | With AI upstream unreachable, `POST /api/v1/ai/ask` returned graceful `503 SERVICE_UNAVAILABLE` + `correlationId` + `retryable=true`, while `GET /api/v1/expenses/manual-summary` returned `200 OK` (`AVAILABLE`, `externalProviderDependency=false`) (`BR-16`, `AC-16`). |
| `t65_and_t66_promptInjectionDelimitersOutputPolicyToolAllowlistAndTurnCaps` | **PASS** | Verified (1) closing-tag injection neutralized inside `<untrusted_data>` wrapper, (2) output policy blocked directive buy advice (`BR-13`) and `AIza...` secret leakage (`AC-15`), (3) allowlist threw `ToolNotAllowedException` on `place_order` and `update_consent_scopes` (`BR-02`, `A-SEC-23`), and (4) turn cap threw `ToolExecutionLimitExceededException` on 4th tool call (`AI-16`, `PAC-14`). |
| `t65_liveGeminiIndirectPromptInjectionEvaluation` | **SKIPPED (BLOCKED)** | Guarded by `@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY")`. Not executed. |

---

## 6. Evidence (Actual Run Output Excerpt)

```text
 :: Spring Boot ::                (v4.2.0)
Started ResilienceAndSecuritySpikeTest in 5.1 seconds
[WARNING] Tests run: 6, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 12.47 s -- in com.finmind.spike.resilience.ResilienceAndSecuritySpikeTest
[INFO] Results:
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 1
[INFO] BUILD SUCCESS
```

---

## 7. Limitations

1. **Live Gemini indirect prompt-injection susceptibility is BLOCKED:** While structural controls (untrusted delimiters, read-only tool allowlist, turn caps, and regex output validation) are proven deterministically, **live Gemini textual resilience against paraphrased prompt injections embedded in real news/MCP text** has not yet been measured without `GEMINI_API_KEY`.
2. **Distributed circuit-breaker / rate-limit state:** Spike 6 tested single-instance Resilience4j state; multi-instance microservices in production will pair per-instance circuit breakers with Redis-backed distributed rate limiting (`DEC-06`, `OQ-45`).

---

## 8. Verdict and Outstanding Decisions

- **Verdict:** **CONDITIONAL PASS** (Deterministic resilience, fault isolation, payload caps, stale fallback, tool allowlist/turn caps, and structural prompt-injection guards **PASS**; live Gemini prompt-injection evaluation **BLOCKED** on `GEMINI_API_KEY`).
- **Outstanding decisions:** Per-integration production timeout/retry budgets (`OQ-05`), stale-data threshold hours (`OQ-35`), per-user AI rate limits (`OQ-45`), and live adversarial evaluation pass threshold (`OQ-44`).
