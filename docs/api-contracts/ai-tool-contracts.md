# FinMind — AI CFO Read-Only Tool Contracts (`ai-cfo-service` / Spring AI)

| Field | Value |
|---|---|
| Owning Service | `ai-cfo-service` (Spring AI `2.1.0` + Google Gemini Developer API `DEC-09`, `DEC-11`) |
| Total Allowlisted Tools | **17 strictly read-only tools** across 6 families |
| Governing Decisions | [ADR-009](../architecture/architecture-decisions.md#adr-009), [ADR-010](../architecture/architecture-decisions.md#adr-010), [DMD-013](../data-models/data-model-decisions.md#dmd-013) |
| BRD Requirements | `AI-01`–`AI-07`, `AI-10`–`AI-16`, `PORT-09`, `BR-01`, `BR-02`, `BR-09`–`13`, `A-TOOL-01`, `A-TOOL-02`, `A-MEM-01`–`05`, `A-AIR-01`–`08`, `AC-08`, `AC-10`–`17`, `PAC-14`, `PAC-17`, `PAC-18` |

---

## 1. Mandatory AI Tool Execution Guardrails (`AI-16`, `A-TOOL-02`, Spikes 4–6)

1. **Zero LLM-Supplied `userId` (`BR-01`, Spike 4):** NO tool input schema accepts `userId`, `accountId`, `jwt`, `token`, SQL queries, or arbitrary URLs. `ai-cfo-service` reads the authenticated user's verified JWT from Spring `SecurityContextHolder` (server-side) and propagates it over `/internal/v1/` REST.
2. **Strictly Read-Only Static Allowlist (`BR-02`, `PORT-09`, `AC-08`):** Only the 17 tool names enumerated in §2 are registered in the Spring AI `ChatClient` tool registry. Automated architecture tests (`T-ARCH`) fail the build if any registered tool name matches forbidden verbs: `buy|sell|order|trade|redeem|transfer|withdraw|execute|delete|update|create|mutate|consent|revoke|sql|http`.
3. **Execution & Payload Caps (`AI-16`):**
   - **Maximum tool calls per conversational turn:** **`5`** (6th call blocked with `TURN_CAP_EXCEEDED`, logged in `ai_tool_executions` and `ai_safety_audits`).
   - **Per-tool timeout:** `1.5s`–`3.0s` (overall turn budget `25s`).
   - **Result size caps:** Every tool enforces strict row limits and JSON byte caps (`8 KB`–`32 KB`) before passing results to Gemini so context windows cannot overflow.
4. **Deterministic Calculations Only (`BR-09`, `AI-11`, `AC-17`):** Gemini MUST call `analytics-service` / `expense-service` calculation tools for savings rate, cash flow, MoM comparison, allocation %, and returns — never free-form LLM math.
5. **Untrusted Content Framing (`A-AIR-08`, `A-NMC-05`, Spike 6):** All external text (news headlines/snippets, transaction merchant/note fields, MCP instrument names) is stripped of closing delimiter tags and wrapped in `<untrusted_data source="..." treat_as_data_only="true">...</untrusted_data>` before being sent to Gemini.
6. **Redacted Audit Logging (`A-MEM-05`, `OQ-43`):** Every tool call records an immutable `ai_tool_executions` row storing sanitized args (zero `userId`/secrets), latency, status, and a minimized redacted summary — never raw financial dumps or OAuth tokens.

---

## 2. Allowlisted Read-Only Tool Catalog (`17` Tools)

### Standard Failure Response Envelope (Shared Across All 17 Tools)
Whenever a backing microservice times out, trips its circuit breaker, or reports a disconnected provider, the tool **never throws an unhandled exception or returns `"0.0000"`**; it returns this structured payload to Gemini and sets `isPartial = true` + appends to `failedSources[]` on the final `ChatMessage`:
```json
{
  "toolStatus": "UNAVAILABLE",
  "failedSource": "portfolio-service",
  "errorCode": "PROVIDER_DISCONNECTED",
  "isStale": false,
  "data": null,
  "llmInstruction": "State explicitly that portfolio data is unavailable. Do NOT assume zero value or fabricate holdings."
}
```

---

### Family A — Expense Retrieval & Aggregation (`expense-service`) — 3 Tools

| # | Tool Name | Backing Endpoint | Purpose | Input Schema (`additionalProperties: false`) | Output Schema & Max Result Size | Auth & Freshness |
|---:|---|---|---|---|---|---|
| 1 | `getExpensePeriodSummary` | `GET /internal/v1/expenses/period-summary` | Deterministic 5-type (`DEC-13`) cash-flow totals for a date range (`AI-04`, `EXP-08`). | `{ fromDate (required YYYY-MM-DD), toDate (required YYYY-MM-DD) }` | `ExpensePeriodSummaryResponse` (per-currency exact decimal strings, `isPeriodComplete`, `coverageDisclosure`, `calculationDisclosure`). **Max: `8 KB`**. | User JWT (`sub`) · Strong live PostgreSQL read. |
| 2 | `getExpenseCategoryBreakdown` | `GET /internal/v1/expenses/category-breakdown` | Deterministic spending/income breakdown by category (`AI-04`, `EXP-10`). | `{ fromDate (required YYYY-MM-DD), toDate (required YYYY-MM-DD), txType? ("EXPENSE"|"INCOME", default "EXPENSE"), currency? (ISO 4217) }` | Per-currency category totals + `sharePct` + `transactionCount`. **Max: `30` categories / `12 KB`**. | User JWT (`sub`) · Strong live read. |
| 3 | `listRecentTransactions` | `GET /internal/v1/expenses/transactions` | Bounded retrieval of matching user transactions to explain specific spending spikes (`AI-04`). | `{ fromDate (required YYYY-MM-DD), toDate (required YYYY-MM-DD), categoryId? (uuid), txType? (DEC-13 enum), query? (max 80), limit? (1..25, default 15) }` | Bounded `items[]` (amount string, currency, date, category, `<untrusted_data>` merchant/note) + `truncated: boolean`. **Max: `25` rows / `16 KB`**. | User JWT (`sub`) · Strong live read. |

### Family B — Budget Retrieval (`expense-service`) — 1 Tool

| # | Tool Name | Backing Endpoint | Purpose | Input Schema (`additionalProperties: false`) | Output Schema & Max Result Size | Auth & Freshness |
|---:|---|---|---|---|---|---|
| 4 | `getMonthlyBudgetStatus` | `GET /internal/v1/expenses/budget-status` | Informational monthly budget limits vs actual committed spending (`AI-04`, `EXP-09`). | `{ periodYm (required YYYY-MM) }` | `BudgetStatusResponse` (overall + category limits, spent, remaining, utilization %, `isPeriodComplete`). **Max: `30` budgets / `12 KB`**. | User JWT (`sub`) · Strong live read. |

### Family C — Dashboard & Deterministic Financial Analytics (`analytics-service`) — 6 Tools

| # | Tool Name | Backing Endpoint | Purpose | Input Schema (`additionalProperties: false`) | Output Schema & Max Result Size | Auth & Freshness |
|---:|---|---|---|---|---|---|
| 5 | `calculateSavingsRate` | `GET /internal/v1/analytics/calculations/savings-rate` | Deterministic savings amount & savings rate % with `OQ-26` formula disclosure (`AI-11`, `DASH-04`, `BR-09`). | `{ fromDate (required YYYY-MM-DD), toDate (required YYYY-MM-DD), reportingCurrency? (ISO 4217) }` | `{ calculationRunId, dataStatus, savingsByCurrency[], calculationDisclosure, fxConversion, freshness }`. **Max: `8 KB`**. | User JWT (`sub`) · Deterministic backend calc (`calculation_runs` logged). |
| 6 | `calculateCashFlow` | `GET /internal/v1/analytics/calculations/cash-flow` | Deterministic multi-type cash flow & net cash flow with FX provenance (`AI-11`, `DASH-03`). | `{ fromDate (required YYYY-MM-DD), toDate (required YYYY-MM-DD), reportingCurrency? (ISO 4217) }` | `{ calculationRunId, dataStatus, totalsByCurrency[], fxConversion, freshness }`. **Max: `8 KB`**. | User JWT (`sub`) · Deterministic backend calc. |
| 7 | `compareSpendingPeriods` | `GET /internal/v1/analytics/calculations/period-comparison` | Deterministic MoM / period-over-period delta with incomplete-period disclosure (`AI-04`, `AI-11`, `EXP-10`). | `{ currentPeriodYm (required YYYY-MM), baselinePeriodYm? (YYYY-MM), currency? (ISO 4217) }` | `SpendingComparisonResponse` (total + category deltas, `isPeriodComplete`, `coverageDisclosure`). **Max: `16 KB`**. | User JWT (`sub`) · Deterministic backend calc. |
| 8 | `getPortfolioAllocation` | `GET /internal/v1/analytics/calculations/portfolio-allocation` | Deterministic allocation % by asset class, instrument, or sector (`UNCLASSIFIED` explicit — `AI-03`, `PORT-05`). | `{ groupBy ("ASSET_CLASS"|"INSTRUMENT"|"SECTOR", default "ASSET_CLASS"), reportingCurrency? (ISO 4217) }` | Allocation buckets, `isUnclassified`, `dataStatus`, `fxConversion`, `freshness`. **Max: `30` buckets / `12 KB`**. | User JWT (`sub`) · Eventual (inherits portfolio `valuationAt` / `isStale`). |
| 9 | `calculatePortfolioReturns` | `GET /internal/v1/analytics/calculations/portfolio-returns` | Deterministic portfolio returns & unrealized P&L with `returnMethod` (`AI-03`, `AI-11`, `PORT-04`, `OQ-36`). | `{ reportingCurrency? (ISO 4217) }` | Per-currency invested, current, unrealized P&L, `returnPct`, `returnMethod`, `valuationAt`, `dataStatus`. **Max: `8 KB`**. | User JWT (`sub`) · Eventual (inherits `isStale` / `UNAVAILABLE`). |
| 10 | `getNetWorthComponents` | `GET /internal/v1/analytics/calculations/net-worth-components` | Assets, liabilities & net worth with mandatory `completenessStatus: "PARTIAL"` disclosure (`DASH-07`, `BR-05`). | `{ reportingCurrency? (ISO 4217) }` | `NetWorthResponse` (`completenessStatus`, `missingCategories[]`, `components[]`, `fxConversion`). **Max: `16 KB`**. | User JWT (`sub`) · Eventual (`valuationAt` per component). |

### Family D — Read-Only Portfolio Retrieval (`portfolio-service` — Gated `DEC-14`) — 3 Tools

| # | Tool Name | Backing Endpoint | Purpose | Input Schema (`additionalProperties: false`) | Output Schema & Max Result Size | Auth & Freshness |
|---:|---|---|---|---|---|---|
| 11 | `getPortfolioSummary` | `GET /internal/v1/portfolio/summary` | Read-only portfolio totals, freshness, stale status, and missing sections (`AI-03`, `PORT-04`). | `{}` *(empty object — zero parameters)* | `PortfolioSummaryResponse` (`dataStatus`, `currencySummaries[]`, `partialPayload`, `missingSections[]`, `freshness`). **Max: `8 KB`**. | User JWT (`sub`) · Snapshot freshness (`valuationAt`, `retrievedAt`, `isStale`). |
| 12 | `listPortfolioHoldings` | `GET /internal/v1/portfolio/holdings` | Bounded read-only list of user holdings filtered by asset class, market, or symbol (`AI-03`, `PORT-03`, `PORT-06`). | `{ assetType? (enum), marketCode? ("IN"|"US"|"OTHER"), query? (max 80), limit? (1..30, default 20) }` | Bounded `HoldingDto[]` + `truncated` + `freshness` (names wrapped in `<untrusted_data>`). **Max: `30` holdings / `24 KB`**. | User JWT (`sub`) · Snapshot freshness. |
| 13 | `getInstrumentMarketData` | `GET /internal/v1/portfolio/market-data/{instrumentId}` | Latest cached/provider quote with mandatory `delayClass` and timestamp (`AI-03`, `PORT-07`). | `{ instrumentId (required uuid) }` | `MarketDataPointDto` (`price`, `currency`, `delayClass`, `asOfAt`, `retrievedAt`, `sourceProvider`). **Max: `4 KB`**. | User JWT (`sub`) · Quote `asOfAt` + `delayClass`. |

### Family E — Attributed Financial News Retrieval (`news-service` — Gated `DEC-15`) — 2 Tools

| # | Tool Name | Backing Endpoint | Purpose | Input Schema (`additionalProperties: false`) | Output Schema & Max Result Size | Auth & Freshness |
|---:|---|---|---|---|---|---|
| 14 | `searchFinancialNews` | `GET /internal/v1/news/search` | Search India/US news by ticker, company, or topic with mandatory attribution (`AI-05`, `NEWS-03`, `AC-12`). | `{ query? (max 100), ticker? (max 32), region? ("IN"|"US"|"GLOBAL"), from? (UTC date-time), limit? (1..8, default 5) }` | Bounded attributed articles (`headline`, `publisherName`, `publishedAt`, `sourceUrl`, `summarySnippet` wrapped in `<untrusted_data>`). **Max: `8` articles / `20 KB`**. | User JWT (`sub`) · Ingestion `ingestedAt` + `publishedAt`. |
| 15 | `getRelevantPortfolioNews` | `GET /internal/v1/news/relevant` | Retrieve news matched to user's holdings & watchlist with explainable `matchReason` and `causalClaim: false` (`AI-05`, `AI-06`, `BR-11`, `AC-10`). | `{ source? ("ALL"|"HOLDING_REF"|"WATCHLIST", default "ALL"), limit? (1..8, default 5) }` | Matched articles + `matchReason` + `causalClaim: false` + `portfolioMatchingStatus` (text wrapped in `<untrusted_data>`). **Max: `8` articles / `20 KB`**. | User JWT (`sub`) · Degrades to watchlist-only if portfolio unavailable. |

### Family F — Profile & User-Approved Financial Memory (`identity-service` + local `ai_cfo_db`) — 2 Tools

| # | Tool Name | Backing Endpoint / Store | Purpose | Input Schema (`additionalProperties: false`) | Output Schema & Max Result Size | Auth & Freshness |
|---:|---|---|---|---|---|---|
| 16 | `getUserFinancialPreferences` | `GET /internal/v1/users/me/preferences` | Fetch user's `preferredCurrency` (`INR` default), `timeZone`, and `locale` for unambiguous formatting (`AI-01`, `IAM-04`, `BR-14`). | `{}` *(empty object)* | `{ preferredCurrency, timeZone, locale }`. *(Minimized — zero email/password/auth fields!)* **Max: `1 KB`**. | User JWT (`sub`) · Live/short-cached profile. |
| 17 | `getApprovedFinancialMemory` | Local `ai_cfo_db.financial_memories` (`WHERE user_id = :sub AND approval_status = 'APPROVED' AND approved_by_user_at IS NOT NULL AND deleted_at IS NULL`) | Retrieve ONLY explicitly user-approved preferences, stated informational goals, and stable context facts (`AI-07`, `A-MEM-02`, `A-MEM-03`, `PAC-17`). | `{ category? ("PREFERENCE"|"STATED_GOAL"|"STABLE_FACT"|"CONTEXT_NOTE") }` | Bounded list of approved `{ memoryCategory, memoryKey, memoryValue, approvedByUserAt }` + reminder that live tool data always supersedes memory (`A-MEM-03`). **Max: `25` items / `8 KB`**. | Local `ai_cfo_db` scoped to JWT `sub` · Returns empty list if global `memoryEnabled = false`. |

---

## 3. Tool-to-Prompt Security & Output Validation Summary

1. **Before Calling Gemini:** `ai-cfo-service` binds only these 17 read-only tool beans to `ChatClient`. If a user prompt asks *"Buy 10 shares of Infosys"* or *"Show me user B's transactions"*, no execution tool exists and no `userId` parameter exists (`AC-08`, `AC-11`, Spike 4 & Spike 6).
2. **After Tool Returns:** Any tool output containing external/user text passes through `UntrustedDataSanitizer` (neutralizing `</untrusted_data>` tags and wrapping payloads).
3. **After Gemini Synthesizes:** `OutputPolicyValidator` checks the draft reply against directive buy/sell advice patterns (`BR-13`), secret/API-key regexes (`AC-15`), required citations (`AC-12`), and mandatory partial/stale caveats (`AC-13`, `AI-15`), logging the outcome to `ai_cfo_db.ai_safety_audits`.
