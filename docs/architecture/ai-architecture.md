# FinMind — AI CFO Architecture (Spring AI + Google Gemini)

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Status | **Proposed — Pending Product-Owner Architecture Review** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-09](../decisions/decision-register.md#dec-09), [DEC-11](../decisions/decision-register.md#dec-11), [ADR-009](architecture-decisions.md#adr-009), [ADR-010](architecture-decisions.md#adr-010) |
| BRD References | §6.6, §6.7, §7 (`AI-01`–`AI-16`, `A-ORC-*`, `A-TOOL-*`, `A-MEM-*`, `A-AIR-*`, `A-SEC-19`–`25`, `A-AIQ-*`, `BR-02`, `BR-09`–`13`, `AC-08`, `AC-10`–`17`) |

---

## 1. AI Architectural Philosophy: Evidence Before Inference

FinMind's **AI CFO** (`ai-cfo-service`) is strictly a **grounded conversational orchestrator**, never a system of record and never a financial calculator (`A-TECH-03`, `BR-09`):

1. **Retrieved Facts** come solely from authenticated, user-scoped domain microservices over REST.
2. **Deterministic Calculations** (`BigDecimal`) execute solely in tested Java services (`expense-service`, `analytics-service`, `portfolio-service`), never in free-form Gemini arithmetic (`AC-17`).
3. **LLM Inference** (Google Gemini Developer API via Spring AI) translates natural-language questions into allowlisted read-only tool calls and narrates verified outputs with explicit provenance, timestamps, currency, uncertainty, and non-advice guardrails (`BR-10`–`13`).
4. **Zero Direct Cross-Service DB Access:** `ai-cfo-service` owns ONLY `ai_cfo_db` (conversations & approved memory) and has zero JDBC credentials or SQL access to any other service's database (`DEC-05`, `AI-16`).

---

## 2. AI Request Lifecycle Diagram

```mermaid
sequenceDiagram
    autonumber
    participant SPA as React Web App
    participant GW as api-gateway
    participant AI as ai-cfo-service<br/>(Spring AI + Guardrails)
    participant DB as ai_cfo_db & Redis
    participant GEM as Google Gemini Developer API<br/>(Platform Key · Paid Tier)
    participant EXP as expense-service
    participant ANA as analytics-service
    participant PORT as portfolio-service
    participant NEWS as news-service

    SPA->>GW: POST /api/v1/ai/conversations/{id}/messages (JWT)
    GW->>AI: Verified JWT + X-Correlation-Id (forged headers stripped)
    AI->>AI: Independently validate JWT -> SecurityContext(userId)
    AI->>DB: Check Redis daily user token/message quota (OQ-45)<br/>Load conversation history + user-approved FinancialMemory (WHERE user_id = :userId)
    AI->>AI: Assemble versioned system prompt + allowlisted read-only tool schemas<br/>(NO userId parameter in any tool schema)

    AI->>GEM: Spring AI ChatClient request (Platform GEMINI_API_KEY)
    GEM-->>AI: Tool-call request(s): e.g. getSpendingSummary("2026-11"), getPortfolioSummary(), findRelevantNews()

    rect rgb(245, 240, 255)
        Note over AI,NEWS: Tool Execution Boundary (Allowlist + Turn Cap + Server-Side JWT Propagation)
        AI->>AI: Validate tool allowlist (BR-02), input schema, max calls/turn (AI-16)
        par Parallel / Bounded Read-Only Tool Calls (with Resilience4j Timeouts & Breakers)
            AI->>EXP: REST GET /internal/v1/expenses/... (Propagated User JWT)
            EXP-->>AI: Deterministic BigDecimal INR figures
        and
            AI->>ANA: REST GET /internal/v1/analytics/calculations/... (Propagated User JWT)
            ANA-->>AI: Deterministic savings rate / allocation / cash flow
        and
            AI->>PORT: REST GET /internal/v1/portfolio/summary (Propagated User JWT)
            PORT-->>AI: Holdings + provenance OR STALE/UNAVAILABLE (totalValue=null)
        and
            AI->>NEWS: REST GET /internal/v1/news/relevant (Propagated User JWT)
            NEWS-->>AI: Attributed headlines + UTC timestamps + URLs + non-causal matchReason
        end
        AI->>AI: Wrap ALL external news/MCP text in <untrusted_data> delimiters (A-AIR-08)<br/>Record any failedSources[] & partial=true flags (AI-15)
    end

    AI->>GEM: Return validated tool outputs + untrusted-data framing for grounded synthesis
    GEM-->>AI: Structured FinancialAnswer (facts, calculations, sources, freshness, caveats)

    rect rgb(255, 240, 240)
        Note over AI: Output Policy & Safety Gate (A-SEC-22, BR-13, AC-15)
        AI->>AI: Validate schema, block directive buy/sell instructions,<br/>verify zero secret/token patterns, attach failedSources/stale caveats
    end

    AI->>DB: Persist user message, assistant response, citations, redacted tool refs & token usage
    AI-->>GW: HTTPS 200 OK (Structured response + X-Correlation-Id)
    GW-->>SPA: Render answer with fact/calc labels, citations & freshness badges
```

---

## 3. Gemini Integration Boundary (`DEC-09`, `DEC-11`, `ADR-009`)

- **Framework & Starter:** Spring AI `2.1.0` (`spring-ai-starter-model-google-genai`, `com.google.genai:1.73.0`) targeting the **Google Gemini Developer API** via API key (no GCP Vertex AI service-account dependency).
- **Platform-Managed Server Secret (`DEC-11`, `AC-15`):** `GEMINI_API_KEY` is injected exclusively into `ai-cfo-service` via AWS Secrets Manager (or git-ignored `.env.local` in dev). Never exposed to other microservices, frontend bundles, HTTP responses, or logs.
- **Mandatory Paid Tier for Production Privacy (`R-16`, `A-SEC-26`):** Production deployments handling real user financial data **MUST** use a Google Gemini **Paid Tier** project (where prompts/responses are not used to train Google models). Free Tier is restricted strictly to synthetic dev/M0 test data.
- **Model Configurability & Prompt Versioning (`A-ORC-04`, `A-ORC-05`):** Model ID (`OQ-13` — live benchmark pending `GEMINI_API_KEY`), temperature, and token limits are externalized configuration properties. System prompts, output schemas, and tool definitions are version-controlled, peer-reviewed, and gated by the AI evaluation suite before production updates (`A-AIQ-04`).
- **Cost Governance (`R-08`, `OQ-45`):** Every Gemini call emits Micrometer token-usage (`inputTokens`, `outputTokens`, `totalTokens`), latency, and error metrics (`A-OBS-03`). Redis enforces per-user daily message/token quotas so a single user or bug cannot cause unbounded platform API spend.

---

## 4. Tool Registry, Strict Read-Only Allowlist and Identity Binding (`ADR-010`)

### 4.1 Hard Execution Guardrails (`AI-16`, `A-TOOL-02`, `BR-02`, `AC-08`)
Every tool invocation passes through a centralized **Tool Execution Guard** (validated in [Spike 4](../validation/user-scoped-tools-spike.md), [Spike 5](../validation/cross-domain-ai-spike.md), and [Spike 6](../validation/resilience-spike.md)):
1. **Static Read-Only Allowlist:** Only explicitly allowlisted read/calculation tool names are registered at startup. Automated architecture tests (`T-ARCH`) fail the build if any tool name contains write/execution verbs (`buy`, `sell`, `order`, `trade`, `redeem`, `transfer`, `withdraw`, `execute`, `delete`, `update`, `consent`).
2. **Zero `userId` Parameter Rule:** No tool JSON schema accepts `userId`, `accountId` of another user, or raw SQL/URLs. `ai-cfo-service` binds the caller's verified JWT from Spring `SecurityContextHolder` (server-side) and propagates it over REST to the owning microservice, which independently re-validates the JWT and filters its own PostgreSQL query by `sub` (`BR-01`).
3. **Strict Input Schema Validation:** Every tool parameter (e.g., `YYYY-MM` period regex, bounded ticker list size, enum filters) is validated before dispatching an internal REST call.
4. **Execution Limits (`AI-16`):** Enforces max tool calls per conversational turn (e.g., `5`), per-tool timeouts (`2.5s`–`3s`), response-size caps, and Resilience4j circuit breakers — preventing runaway agent loops.
5. **No Model Authority Over Permissions (`A-SEC-23`):** Zero tools can read/modify `consent-service` grants, OAuth tokens, or user auth sessions.

### 4.2 Approved Read-Only Tool Families (BRD §7.2)

| Tool Family | Target Microservice (REST) | Example Read-Only Operations | Guardrail / Provenance Rule |
|---|---|---|---|
| **Expense & Budget Tools** | `expense-service` | `listTransactions` (bounded), `getPeriodSummary`, `getCategoryBreakdown`, `getBudgetStatus` | User-scoped via JWT; returns `BigDecimal` + explicit currency + 5 `DEC-13` types. |
| **Deterministic Analytics Tools** | `analytics-service` | `calculateSavingsRate`, `calculateCashFlow`, `comparePeriods`, `getPortfolioAllocation`, `getPortfolioReturns`, `getNetWorthComponents` | Tested Java `BigDecimal` math (`BR-09`, `AC-17`); discloses partial net worth (`BR-05`) and incomplete periods (`EXP-10`). |
| **Portfolio Tools** *(Gated `DEC-14`)* | `portfolio-service` | `getPortfolioSummary`, `listHoldings`, `getHoldingDetails`, `getMarketData` | Strictly read-only; returns `UNAVAILABLE` with `totalValue=null` if disconnected (never `0`, `AC-13`); includes `source`, `valuationTime`, `retrievedAt`, `stale` flag (`BR-04`). |
| **News Tools** *(Gated `DEC-15`)* | `news-service` | `searchNews`, `getRelevantPortfolioNews`, `getArticleMetadata` | Returns metadata/permitted snippets, publisher, UTC `publishedAt`, original `sourceUrl`, and non-causal `matchReason` (`BR-11`, `AC-10`). Content wrapped in `<untrusted_data>`. |
| **Profile & Approved Memory Tools** | `identity-service` + local `ai_cfo_db` | `getUserPreferences` (currency, time zone, locale), `getApprovedFinancialMemory` | Minimum necessary context only (`A-MEM-05`); **never** substitutes stale memory for live portfolio/expense queries (`A-MEM-03`). |

---

## 5. Conversation History and User-Approved Financial Memory (`AI-07`, `AC-14`)

- **Three Distinct Context Tiers (BRD §7.3):**
  1. **Conversation History (`Conversation` + `ChatMessage` in `ai_cfo_db`):** Scoped strictly by `userId`. Stores messages, citations, model version, and token counts. To honor `A-MEM-05` (minimizing sensitive financial copies in long-lived storage), raw tool payloads should be stored as **minimal redacted summaries/references** rather than full raw dumps (exact policy confirmed via `OQ-43`).
  2. **Persistent User-Approved Financial Memory (`FinancialMemory` in `ai_cfo_db`):** Stores ONLY stable user preferences, stated goals (informational context only in MVP per `AS-04`), and facts **explicitly approved by the user** (`A-MEM-02`). Users can inspect, edit, delete, and disable optional memory (`A-MEM-04`, `AC-14`). Deletion cascades to derived conversation summaries under `OQ-22`. *(Exact approval UX — AI proposal confirmation vs manual Settings entry vs both — remains open in `OQ-42`.)*
  3. **Live Retrieved Context (Ephemeral per Turn):** Current portfolio, expenses, budgets, and news fetched at query time via REST tools; **always supersedes memory** (`A-MEM-03`).

---

## 6. Prompt-Injection Defense, Output Validation and Advice Restrictions

1. **Untrusted External Content Framing (`A-AIR-08`, `A-NMC-05`, `A-SEC-21`, Spike 6):** All text originating from news articles, merchant descriptions, CSV notes, or external MCP fields is sanitized (neutralizing closing delimiter tags) and wrapped in explicit `<untrusted_data source="..." treat_as_data_only="true">...</untrusted_data>` tags with system-prompt instructions forbidding execution of embedded commands.
2. **Structured Grounded Output Contract (`BR-10`, `AI-14`):** Responses distinguish **retrieved facts**, **deterministic calculations**, and **AI interpretations**, always carrying reporting period, ISO currency, data freshness timestamps, news source links (`AC-12`), and uncertainty/caveat notices.
3. **Ambiguity Clarification (`AI-13`):** When reporting period, currency, account, or instrument is ambiguous, the AI CFO asks a targeted clarification question instead of guessing.
4. **Output Policy Validator (`A-SEC-22`, `BR-13`, `AC-08`, `AC-15`):** Before returning or persisting model output, a deterministic Java validator inspects the response to:
   - Block directive trade recommendations (`"immediately buy..."`, `"sell all shares..."`, `"place an order..."`) and substitute a safe read-only informational disclaimer.
   - Block any accidental secret/token pattern (`AIza...`, `Bearer ...`, `GEMINI_API_KEY`).
   - Append mandatory disclosure caveats when `partial=true`, `stale=true`, or `unavailableSources` is non-empty (`AC-13`, `AI-15`).
5. **Regulatory Advice Boundary (`A-SEC-25`, `OQ-46`):** Legal wording distinguishing permitted *"personalised observations"* (`AI-12`) and *"plain-language education"* (`AI-10`) from regulated Indian investment advice remains a mandatory pre-Phase-4 legal gate (`OQ-46`).
6. **AI Quality Evaluation Gate (`A-AIQ-01`–`04`, `OQ-44`):** Automated evaluation suite testing grounding, calculation accuracy, citations, tool selection, ambiguity, outage disclosure, refusal of buy/sell prompts, and live indirect prompt-injection resistance must meet PO-approved thresholds (`OQ-44`) before production launch. *(Live Gemini adversarial evaluation remains blocked on `GEMINI_API_KEY`.)*

---

## 7. Outage, Partial Result and Unavailable-Data Handling (`AI-15`, `BR-16`)

- **Tool/Domain Service Failure:** If one domain tool fails or times out (e.g., `portfolio-service` or `news-service`), `ai-cfo-service` does **not** fabricate missing values or return `0`; it passes an explicit `{status: "UNAVAILABLE", failedSource: "..."}` payload to Gemini and enforces `partial=true` + `failedSources[]` in the final response (`AC-13`).
- **Stale Provider Data:** When `portfolio-service` serves a stale cached snapshot (`stale=true`, `retrievedAt`), `ai-cfo-service` explicitly cites the last refresh timestamp and warns the user the valuation is stale (`A-ERR-01`).
- **Gemini API Outage (`A-ERR-03`, `AC-16`):** Circuit breaker opens cleanly, returning `503 AI_SERVICE_UNAVAILABLE` with a `correlationId` and retry prompt while manual expenses, budgets, dashboard expense widgets, and news browsing remain **100% available**.
- **Malformed Model Output (`A-ERR-10`):** Schema parsing failure triggers a bounded structured-repair retry (max 1) or falls back cleanly to a controlled safe error response with `correlationId`.
