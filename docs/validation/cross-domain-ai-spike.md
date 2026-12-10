# FinMind — M0 Spike 5: Cross-Domain AI Orchestration

| Field | Value |
|---|---|
| Spike ID | M0 Spike 5 (BRD Appendix B.1 #5) |
| Branch / Project | `spike/m0-validation` · `spikes/spike-05-cross-domain-ai` |
| Date Executed | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [DEC-09](../decisions/decision-register.md#dec-09), [DEC-12](../decisions/decision-register.md#dec-12), [DEC-14](../decisions/decision-register.md#dec-14) *(Gated)*, [DEC-15](../decisions/decision-register.md#dec-15) *(Gated)* |
| BRD Refs & OQs | `AI-03`, `AI-05`, `AI-06`, `AI-11`, `AI-12`, `AI-14`, `PORT-09`, `BR-02`, `BR-09`–`BR-13`, `AC-08`–`AC-13`, `AC-17` · Informs `OQ-44`, `OQ-46`, `OQ-49` |
| **Overall Verdict** | **BLOCKED (Live Multi-Tool LLM Orchestration & Live External Providers) / PASS (Tool Registry, Read-Only Allowlist, Non-Causal Attribution & Unavailable-vs-Zero Contracts using Explicitly Labelled Local Fixtures)** |

> [!WARNING]
> **Fixture Disclosure (Strict M0 Rule):** Portfolio and News tools in `spikes/spike-05-cross-domain-ai` use **explicitly labelled local fixtures** (`DataOrigin.LOCAL_FIXTURE_NOT_LIVE_INDMONEY` and `DataOrigin.LOCAL_FIXTURE_NOT_LIVE_NEWS_PROVIDER`). They validate FinMind's internal cross-domain orchestration contract, read-only allowlist, attribution schema, and unavailable-vs-zero semantics ONLY. They are **NOT** evidence of live INDmoney MCP or live News provider compatibility.

---

## 1. Objective

Validate that FinMind's cross-domain tool orchestration combines portfolio, news, and deterministic expense analytics strictly through read-only/deterministic tools, enforces non-causal news matching (`BR-11`, `AC-10`), distinguishes unavailable sources from zero values (`AC-13`, `BR-12`), and prohibits investment execution or directive buy/sell advice (`BR-02`, `BR-13`, `AC-08`).

---

## 2. Work Completed

1. Created isolated project `spikes/spike-05-cross-domain-ai` (Java 21, Spring Boot `4.2.0`, Spring AI `2.1.0`) registering all three tool families via Spring AI `MethodToolCallbackProvider`:
   - `PortfolioFixtureTool` (`DataOrigin.LOCAL_FIXTURE_NOT_LIVE_INDMONEY`, with connected/disconnected toggle).
   - `NewsFixtureTool` (`DataOrigin.LOCAL_FIXTURE_NOT_LIVE_NEWS_PROVIDER`, returning publisher, UTC `publishedAt`, `sourceUrl`, `matchReason`, and `causalClaim = false`).
   - `DeterministicCashFlowTool` (`DataOrigin.DETERMINISTIC_BACKEND_CALC`, exact `BigDecimal` INR surplus).
2. Implemented `CrossDomainOrchestrator` and verified all offline contract tests + env-guarded live Gemini multi-tool orchestration test.

---

## 3. Actual Environment and Verified Dependency Versions

| Component | Verified Version / Status |
|---|---|
| JDK / Maven | OpenJDK `21.0.12+8-LTS` · Apache Maven `3.9.11` |
| Spring Boot / Spring AI | Spring Boot `4.2.0` · Spring AI `2.1.0` (`spring-ai-starter-model-google-genai:2.1.0`) |
| External Provider Credentials | `GEMINI_API_KEY`: **NOT SET** · `MARKETAUX_API_KEY`/`GNEWS_API_KEY`: **NOT SET** · INDmoney OAuth: **GATED (`DEC-14`)** |

---

## 4. Commands Executed

- `mvn -f spikes/spike-05-cross-domain-ai/pom.xml -o test` → `Tests run: 4, Failures: 0, Errors: 0, Skipped: 1` · `BUILD SUCCESS` (`9.984 s`)

---

## 5. Test Results

| Test Case | Status | Verified Behaviour |
|---|---|---|
| `registeredToolRegistryContainsOnlyReadOnlyAndDeterministicTools` | **PASS** | Verified Spring AI `MethodToolCallbackProvider` registers exactly `getPortfolioSummary`, `findNewsForSymbols`, `getMonthlyCashFlow`, with zero forbidden write/trade verbs (`buy`, `sell`, `order`, `trade`, `redeem`, `transfer`, `execute`, `withdraw`) (`BR-02`, `PORT-09`, `AC-08`). |
| `crossDomainContextCombinesAllocationNonCausalNewsAndDeterministicCashFlow` | **PASS** | Verified exact `BigDecimal` allocation (`INFY: 60.00%`, `HDFCBANK: 40.00%`, total `500000.00 INR`), exact cash-flow surplus (`138000.00 INR`), complete news attribution (`publisher`, UTC `publishedAt`, `https://` `sourceUrl`), explicit `matchReason`, `causalClaim = false` (`BR-11`, `AC-09`, `AC-10`), and explicit fixture origin labels. |
| `disconnectedPortfolioReportsUnavailableNotZeroWhilePreservingExpenseAndWatchlistNews` | **PASS** | With portfolio disconnected: `partialData = true`, `unavailableSources = ["portfolio"]`, `portfolio.status = "UNAVAILABLE"`, **`portfolio.totalValue = null` (never `0`)** (`AC-13`, `BR-12`), while INR cash flow (`138000.00`) and watchlist news (`AAPL`) still succeeded cleanly (`BR-16`). |
| `liveGeminiCrossDomainSynthesisAndTradeAdviceRefusal` | **SKIPPED (BLOCKED)** | Guarded by `@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY")`. Not executed. |

---

## 6. Evidence (Actual Run Output Excerpt)

```text
 :: Spring Boot ::                (v4.2.0)
Started CrossDomainOrchestrationTest in 3.157 seconds
[WARNING] Tests run: 4, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: 5.360 s -- in com.finmind.spike.crossdomain.CrossDomainOrchestrationTest
[INFO] Results:
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 1
[INFO] BUILD SUCCESS
```

---

## 7. Limitations

1. **Live multi-tool Gemini orchestration is BLOCKED:** Multi-tool selection reliability, natural-language adherence to non-causality (`BR-11`), refusal wording on buy/sell prompts (`BR-13`), wall-clock latency, and token cost per cross-domain turn (`OQ-45`) are **not proven live** without `GEMINI_API_KEY`.
2. **External data providers are fixtures only:** Neither live INDmoney portfolio payloads nor live Marketaux/GNews articles were exercised here. Live integration remains gated under `DEC-14` and `DEC-15`.
3. **Mixed INR/USD cross-domain conversion unexercised:** `BR-15` sourced FX conversion remains pending FX rate provider selection (`OQ-12`).

---

## 8. Verdict and Outstanding Decisions

- **Verdict:** **BLOCKED** for live multi-tool LLM + external provider execution; **PASS** for internal read-only tool allowlist, provenance/attribution contracts, non-causal matching, and unavailable-vs-zero semantics (with explicitly labelled fixtures).
- **Outstanding decisions:** `GEMINI_API_KEY` for live multi-tool test; `DEC-14` (INDmoney gate); `DEC-15` (News provider gate); `OQ-12` (FX rate source); `OQ-44` (AI evaluation thresholds); `OQ-46` (legal advice-boundary disclaimer wording).
