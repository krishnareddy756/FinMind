# FinMind — M0 Spike 1: Google Gemini + Spring AI Integration

| Field | Value |
|---|---|
| Spike ID | M0 Spike 1 (BRD Appendix B.1 #1) |
| Branch / Project | `spike/m0-validation` · `spikes/spike-01-gemini-spring-ai` |
| Date Executed | 10 December 2026 |
| Governing Decisions | [DEC-07](../decisions/decision-register.md#dec-07), [DEC-09](../decisions/decision-register.md#dec-09), [DEC-11](../decisions/decision-register.md#dec-11), [DEC-12](../decisions/decision-register.md#dec-12), [DEC-13](../decisions/decision-register.md#dec-13) |
| BRD Refs & OQs | `A-ORC-01`–`A-ORC-05`, `AI-01`, `AI-11`, `BR-09`, `AC-15`, `AC-17` · `OQ-02`, `OQ-13`, `OQ-45` |
| **Overall Verdict** | **BLOCKED** *(Compatibility, Maven resolution, auto-configuration, tool/schema wiring & secret-log hygiene **PASS** offline; **Live Gemini API inference, structured output, tool calling & token/latency tests are BLOCKED** because `GEMINI_API_KEY` is not set in the local environment.)* |

---

## 1. Objective

Validate official compatibility between **Java 21**, **Spring Boot**, **Spring AI**, and the **Google Gemini Developer API** (using a platform-managed server-side API key per `DEC-11`, without requiring GCP Vertex AI service-account credentials), and test live inference, structured output binding, deterministic `@Tool` calling, multi-turn `ChatMemory`, and secret hygiene (`AC-15`).

---

## 2. Work Completed

1. **Official Maven Central & Spring AI compatibility research:** Verified exact published GA versions of `spring-boot-starter-parent`, `spring-ai-bom`, `spring-ai-starter-model-google-genai`, and `spring-ai-starter-mcp-client` directly from Maven Central (`repo1.maven.org`).
2. **Gemini Developer API model & data-privacy research:** Checked Google AI Studio / `ai.google.dev` terms confirming that **Paid Tier** API usage does **not** use prompts/responses for Google model training, whereas **Free Tier** permits Google product-improvement use (critical privacy constraint for Indian personal financial data under `A-SEC-26` / `R-16`). Also confirmed `gemini-2.5-*` base aliases are phasing/auto-routing toward newer generations (`gemini-3.5-flash` / `gemini-3.6-flash` / `gemini-4-hydrogen`), reinforcing `A-ORC-04` (configurable model string).
3. **Isolated spike project creation:** Created `spikes/spike-01-gemini-spring-ai` (Maven, Java 21, Spring Boot `4.2.0`, Spring AI `2.1.0`) containing:
   - `FinancialAnswer` typed record matching BRD §7.4 response fields.
   - `DeterministicFinanceTools` (`@Tool calculateSavingsRate`) using exact `BigDecimal` INR math (`BR-09`, `DEC-12`, `DEC-13`).
   - `GeminiSpikeService` wiring `ChatClient.Builder`, `MessageChatMemoryAdvisor` (`ChatMemory`), `.tools(...)`, and `.entity(FinancialAnswer.class)`.
   - Offline setup/wiring/secret-hygiene test (`GeminiSpringAiSetupTest`) and env-guarded live suite (`GeminiLiveValidationTest`).
4. **Build, dependency inspection & bytecode audit:** Executed Maven tests, captured `mvn dependency:tree`, and inspected `GoogleGenAiChatModel$ChatModel` enum constants via `javap`.

---

## 3. Actual Environment and Verified Dependency Versions

### 3.1 Local environment

| Component | Verified Value |
|---|---|
| OS | Windows 11 (`amd64`) |
| JDK | Eclipse Adoptium OpenJDK `21.0.12+8-LTS` |
| Maven | Apache Maven `3.9.11` |
| Credential check | `GEMINI_API_KEY`: **NOT SET** · `GOOGLE_API_KEY`: **NOT SET** · `SPRING_AI_GOOGLE_GENAI_API_KEY`: **NOT SET** |

### 3.2 Verified Maven Central GA compatibility matrix (as of 10 Dec 2026)

Verified directly from `repo1.maven.org` starter POMs (`spring-ai-starter-model-google-genai-<v>.pom`):

| Release Track | `spring-ai-bom` (GA) | Spring Boot Built Against | `spring-ai-starter-model-google-genai` | `spring-ai-starter-mcp-client` | Recommendation |
|---|---|---|---|---|---|
| **2.1.x (Latest GA)** | **`2.1.0`** | **`4.2.0`** (Spring Framework `7.1.0`, Jackson `3.1.8`) | `2.1.0` (`com.google.genai:1.73.0`) | `2.1.0` (native MCP + OAuth2/Streamable HTTP) | **Tested in Spike 1 & 2.** Recommended default for greenfield FinMind microservices unless a downstream starter (e.g. Springdoc/Resilience4j) shows Boot 4.2 incompatibility in M0/Architecture review. |
| **2.0.x (GA Patch)** | `2.0.3` | `4.1.3` | `2.0.3` | `2.0.3` | Prior Boot 4.1 line. |
| **1.1.x (Boot 3 LTS)** | `1.1.8` | `3.5.15` (compatible w/ `3.5.16`) | `1.1.8` | `1.1.8` *(MCP OAuth2 relies more on community extensions)* | Documented fallback if Boot 4.2 third-party ecosystem gaps emerge. |

### 3.3 Exact resolved dependencies in `spikes/spike-01-gemini-spring-ai`

| Artifact | Resolved Version |
|---|---|
| `org.springframework.boot:spring-boot-starter-parent` | `4.2.0` |
| `org.springframework:spring-core` | `7.1.0` |
| `org.springframework.ai:spring-ai-bom` | `2.1.0` |
| `org.springframework.ai:spring-ai-starter-model-google-genai` | `2.1.0` |
| `org.springframework.ai:spring-ai-google-genai` | `2.1.0` |
| `com.google.genai:google-genai` | `1.73.0` |
| `tools.jackson.core:jackson-core` | `3.1.8` *(Note: `com.fasterxml.jackson.core:jackson-core:2.21.8` also pulled transitively by `com.google.genai`)* |
| `io.micrometer:micrometer-core` | `1.18.0` |
| `org.junit.jupiter:junit-jupiter` | `6.1.3` |
| `org.mockito:mockito-core` | `5.24.0` |

---

## 4. Commands Executed

1. Credential presence check (boolean only, zero values printed):
   `foreach ($k in @("GEMINI_API_KEY","GOOGLE_API_KEY","SPRING_AI_GOOGLE_GENAI_API_KEY")) { ... }` → all `NOT SET`.
2. Maven Central POM queries against `https://repo1.maven.org/maven2/org/springframework/ai/...` (`spring-ai-bom`, `spring-ai-starter-model-google-genai` `1.1.8`/`2.0.3`/`2.1.0`, `spring-ai-starter-mcp-client`).
3. Spike build & test execution:
   `mvn -f spikes/spike-01-gemini-spring-ai/pom.xml test`
4. Resolved dependency tree:
   `mvn -f spikes/spike-01-gemini-spring-ai/pom.xml dependency:tree`
5. Built-in Gemini model enum inspection:
   `javap -cp "...\spring-ai-google-genai-2.1.0.jar" 'org.springframework.ai.google.genai.GoogleGenAiChatModel$ChatModel'`

---

## 5. Test Results

| Test Class | Test Case | Status | Scope / Meaning |
|---|---|---|---|
| `GeminiSpringAiSetupTest` | `contextLoadsGoogleGenAiChatModelWithApiKeyConfiguration` | **PASS** | Spring Boot `4.2.0` + Spring AI `2.1.0` auto-configured `GoogleGenAiChatModel`, `ChatClient.Builder`, `ChatMemory` using `spring.ai.google.genai.api-key` (no Vertex AI GCP project required). Verified sentinel API key never appeared in captured startup logs (`AC-15`). |
| `GeminiSpringAiSetupTest` | `beanOutputConverterGeneratesJsonSchemaForFinancialAnswer` | **PASS** | `BeanOutputConverter<FinancialAnswer>` generated valid JSON schema containing `summary`, `currency`, `reportingPeriod`, `dataFreshness`, `partialData`, `calculations`, `caveats`. |
| `GeminiSpringAiSetupTest` | `deterministicToolRegistersAndComputesExactBigDecimalValues` | **PASS** | `MethodToolCallbackProvider` discovered `@Tool calculateSavingsRate` with parameter schema (`period`, `totalIncome`, `totalExpenses`); verified exact `BigDecimal` output (`110749.50` INR, `59.86%`). |
| `GeminiLiveValidationTest` | `liveBasicInferenceAndTokenMetadata` (T1.1 & T1.5) | **SKIPPED (BLOCKED)** | Guarded by `@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY")`. Not executed. |
| `GeminiLiveValidationTest` | `liveStructuredOutputAndDeterministicToolCalling` (T1.2 & T1.3) | **SKIPPED (BLOCKED)** | Guarded by `GEMINI_API_KEY`. Not executed. |
| `GeminiLiveValidationTest` | `liveMultiTurnMemoryPreservesContext` (T1.4) | **SKIPPED (BLOCKED)** | Guarded by `GEMINI_API_KEY`. Not executed. |

**Maven summary:** `Tests run: 6, Failures: 0, Errors: 0, Skipped: 3` · `BUILD SUCCESS` (total time `44.784 s` including initial Maven downloads; test class elapsed `7.004 s`).

---

## 6. Evidence

### 6.1 Maven test output excerpt
```text
 :: Spring Boot ::                (v4.2.0)
Starting GeminiSpringAiSetupTest using Java 21.0.12
Started GeminiSpringAiSetupTest in 4.674 seconds
[INFO] Running com.finmind.spike.gemini.GeminiLiveValidationTest
[WARNING] Tests run: 3, Failures: 0, Errors: 0, Skipped: 3 -- in com.finmind.spike.gemini.GeminiLiveValidationTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0 -- in com.finmind.spike.gemini.GeminiSpringAiSetupTest
[INFO] Results:
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 3
[INFO] BUILD SUCCESS
```

### 6.2 Verified `GoogleGenAiChatModel$ChatModel` constants (`spring-ai-google-genai:2.1.0`)
```text
GEMINI_2_0_FLASH, GEMINI_2_0_FLASH_LIGHT,
GEMINI_2_5_PRO, GEMINI_2_5_FLASH, GEMINI_2_5_FLASH_LIGHT,
GEMINI_3_PRO_PREVIEW, GEMINI_3_0_PRO_PREVIEW, GEMINI_3_1_PRO_PREVIEW,
GEMINI_3_FLASH_PREVIEW, GEMINI_3_1_FLASH_LITE, GEMINI_3_1_FLASH_LITE_IMAGE,
GEMINI_3_5_FLASH, GEMINI_3_5_FLASH_LITE, GEMINI_3_6_FLASH
```
*(Model name is configured as a `String` property via `spring.ai.google.genai.chat.options.model`, allowing newer Gemini Developer API model IDs such as `gemini-4-hydrogen` without code changes per `A-ORC-04`.)*

---

## 7. Limitations and Findings

1. **Live Gemini validation is BLOCKED (not proven):** Because `GEMINI_API_KEY` is not present locally, live HTTP round-trips, structured JSON adherence across repeated runs, real Gemini tool-calling selection accuracy, latency, and token consumption are **unverified**.
2. **Dual Jackson major versions on classpath:** Spring Boot `4.2.0` uses Jackson 3 (`tools.jackson.core:3.1.8`) while `com.google.genai:1.73.0` transitively brings Jackson 2 (`com.fasterxml.jackson.core:2.21.8`). They coexist cleanly under separate package roots (`tools.jackson` vs `com.fasterxml.jackson`), which compiled and booted cleanly here, but should be watched in serialization/DTO annotations across microservices.
3. **Gemini API Tier Privacy Requirement (`R-16`, `A-SEC-26`):** Production usage with real personal financial data **must use a Paid Tier** (where Google does not train on API prompts/outputs), not the Free Tier. Free Tier is acceptable only with synthetic test data during M0 spikes.
4. **No live verification of `spring-ai-starter-model-google-genai` HTTP error path redaction:** Error-path log redaction under HTTP 401/403/429/500 responses must be confirmed during live Spike 1 and Spike 6 runs.

---

## 8. Verdict and Outstanding Decisions

- **Verdict:** **BLOCKED** for live Gemini validation; **PASS** for Java 21 + Spring Boot `4.2.0` + Spring AI `2.1.0` (`spring-ai-starter-model-google-genai`) compatibility and project setup.
- **To unblock:** Set a local `GEMINI_API_KEY` environment variable (synthetic-data dev key; never committed) and re-run:
  `mvn -f spikes/spike-01-gemini-spring-ai/pom.xml test`
- **Outstanding decisions:**
  - `OQ-02`: Confirm Spring Boot `4.2.0` + Spring AI `2.1.0` vs Boot `3.5.16` + Spring AI `1.1.8` (after checking Resilience4j / Springdoc / Spring Security OAuth2 starters in Phase 1 / Wave 2).
  - `OQ-13`: Select exact target Gemini model ID (e.g., `gemini-3.5-flash` / `gemini-3.6-flash` / `gemini-4-hydrogen`) after live latency, structured-output, and tool-calling benchmarks.
  - `OQ-45`: Set per-user token/message limits and monthly cost budget based on live token telemetry.
