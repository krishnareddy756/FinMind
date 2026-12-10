# FinMind — Requirements Traceability Matrix (RTM)

| Field | Value |
|---|---|
| Source | BRD v1.0. Companion documents: [functional-requirements.md](functional-requirements.md), [business-rules.md](business-rules.md), [acceptance-criteria.md](acceptance-criteria.md), [non-functional-requirements.md](non-functional-requirements.md), [development-roadmap.md](development-roadmap.md), [microservice-boundaries.md](../architecture/microservice-boundaries.md), [data-dictionary.md](../data-models/data-dictionary.md), [api-requirements-traceability.md](../api-contracts/api-requirements-traceability.md), [implementation-traceability-matrix.md](../implementation/implementation-traceability-matrix.md) |
| Status | **Updated for SDD Phases 1–4 Specifications (8 Physical Microservices · 61 DB Tables · 94 Public + 21 Internal Endpoints · 17 AI Tools · 11 Events).** No production code exists yet; every production test status is `Planned`. |

## 1. How to read this matrix

**Trace chain:** `BRD Requirement ID → Business Module → Proposed Microservice → API/Capability → Acceptance Criteria → Test Coverage` (plus the roadmap module that delivers it).

> [!IMPORTANT]
> **Approved Microservices Direction (`DEC-01` / `ADR-001`):** Product Owner direction explicitly **supersedes BRD Appendix A.1** (modular monolith) and adopts **physical microservices from day one**. SDD Phase 1 ([microservice-boundaries.md](../architecture/microservice-boundaries.md), [ADR-002](../architecture/architecture-decisions.md#adr-002)) finalizes **8 independently deployable microservices** (`api-gateway` + 7 domain services) and explicitly defers `notification-service` to post-MVP (`M11`).

> [!NOTE]
> **Authoritative Phase 2–4 Specifications:** Detailed database schemas live in [docs/data-models/](../data-models/data-dictionary.md), OpenAPI 3.1 & RabbitMQ contracts live in [docs/api-contracts/](../api-contracts/api-requirements-traceability.md), and the milestone-by-milestone engineering blueprint lives in [docs/implementation/](../implementation/implementation-traceability-matrix.md).

### 1.1 Finalized MVP microservices (Phase 1 — [ADR-002](../architecture/architecture-decisions.md#adr-002))

| Proposed microservice | BRD A.2 alignment | Responsibility (Phase 1 finalized boundary) |
|---|---|---|
| `api-gateway` | common (edge) | Single HTTP/HTTPS edge ingress, routing, CORS, Redis rate limiting, correlation ID, JWT pre-check, forged-header stripping |
| `identity-service` | identity | Registration, authentication, Google OIDC, JWT/JWKS issuance, session revocation, **User Profile (`IAM-04`)**, Data Rights (`IAM-06`) orchestration, auth email adapter |
| `consent-service` | consent | Provider & platform Consent Records (`IAM-07`, `BR-03`), External Connections, **KMS-encrypted OAuth Token Vault**, and centralized **immutable redacted `AuditEvent` store** (via RabbitMQ) |
| `portfolio-service` | portfolio | Canonical portfolio models, strictly read-only `PortfolioProviderAdapter` (INDmoney MCP gated `DEC-14`), snapshots, market data, capability matrix |
| `expense-service` | expenses | Transactions (5 `DEC-13` types), categories, **Budgets (`EXP-09`)**, two-step CSV/Excel import pipeline, transaction export (zero external provider dependencies — `BR-16`) |
| `news-service` | news | `NewsProviderAdapter` (Marketaux candidate / GNews fallback gated `DEC-15`), India/US attributed metadata, watchlist, bookmarks, explainable non-causal matching |
| `ai-cfo-service` | ai | Spring AI + Google Gemini (platform key `DEC-11`, Paid Tier prod), read-only tool allowlist & turn caps, server-side JWT propagation, conversations & user-approved memory |
| `analytics-service` | analytics | Consolidated Overview Dashboard projections (`DASH-*`), deterministic calculation engine (`BR-09`, `AI-11`), partial Net Worth logic (`BR-05`), sourced FX boundary (`BR-15`) |
| `libs/` *(non-domain shared utilities)* | common | Shared error envelopes, correlation-ID/JWT filter utilities, `BigDecimal`/ISO-currency/time types, redacted log converters — **zero domain entities or shared DB access** |

### 1.2 Test-coverage legend

| Code | Test type | Code | Test type |
|---|---|---|---|
| U | Unit | SEC | Security (authN/Z, IDOR/tenant isolation, secrets) |
| I | Integration (Spring Boot Test + Testcontainers) | RES | Resilience / fault injection |
| C | Contract (provider adapters against recorded payloads or stubs) | AIE | AI evaluation set (§16.3) |
| E2E | End-to-end UI (web, desktop and mobile viewports) | ARCH | Architecture/static rules (module boundaries, tool allowlist) |
| PERF | Load/performance | A11Y | Accessibility (WCAG 2.2 AA) |

**Planned test suites:** `T-IAM`, `T-CONSENT`, `T-EXP`, `T-IMP`, `T-BUD`, `T-PORT`, `T-MCP-C` (MCP contract), `T-DASH`, `T-NEWS`, `T-AI`, `T-AI-EVAL`, `T-SEC-ISO` (cross-user isolation), `T-SEC-SECRETS`, `T-RES`, `T-ARCH`, `T-DATA-RIGHTS`.

**Acceptance column:** `AC-xx` = formal BRD criterion. `PAC-xx` = proposed criterion awaiting product-owner approval ([acceptance-criteria.md §3](acceptance-criteria.md#3-coverage-gaps-must-requirements-without-a-formal-ac)). `Inline` = BRD row-level acceptance note only.

---

## 2. Functional requirements traceability

### 2.1 Identity, Authentication and Profile (BRD §6.1)

| BRD ID | Pri | Business module | Candidate service | API / capability (indicative) | Acceptance | Test coverage | Roadmap | Status |
|---|---|---|---|---|---|---|---|---|
| IAM-01 | Must | Identity & Profile | identity-service | `POST /api/v1/auth/register`, `POST /api/v1/auth/verify-email`; password hashing; email-verified gate for integrations | AC-01, Inline | U, I, E2E, SEC · T-IAM | M1 | Planned |
| IAM-02 | Must | Identity & Profile | identity-service | Google OIDC login (`/oauth2/authorization/google` + callback); identity linking after verified ownership | AC-01, Inline | I, E2E, SEC · T-IAM | M1 | Planned |
| IAM-03 | Must | Identity & Profile | identity-service | `POST /api/v1/auth/logout`; `GET/DELETE /api/v1/me/sessions/{id}` | AC-01 (partial), PAC-01 | I, E2E, SEC · T-IAM | M1 | Planned |
| IAM-04 | Must | Identity & Profile | identity-service | `GET/PATCH /api/v1/me/profile` (display name, locale, time zone, currency) | PAC-02, AC-02 | U, I, E2E · T-IAM | M1 | Planned |
| IAM-05 | Must | Identity & Profile | identity-service | `POST /api/v1/auth/password-reset/request` and `/confirm`; `POST /api/v1/auth/verify-email/resend`; single-use, time-limited tokens | PAC-03 | U, I, E2E, SEC · T-IAM | M1 | Planned |
| IAM-06 | Must | Identity & Profile / Data rights | identity-service (orchestrates all services) | `POST /api/v1/me/export-requests`, `POST /api/v1/me/deletion-requests`; cross-service deletion/export workflow; audit | PAC-04 | I, E2E, SEC · T-DATA-RIGHTS | M10 | Planned |
| IAM-07 | Must | Consent & Connections | consent-service | `GET/POST /api/v1/consents`, `DELETE /api/v1/consents/{id}`, `GET /api/v1/connections` | AC-18, AC-02, Inline | U, I, E2E, SEC · T-CONSENT | M2 | Planned |

### 2.2 Financial Overview Dashboard (BRD §6.2)

| BRD ID | Pri | Business module | Candidate service | API / capability (indicative) | Acceptance | Test coverage | Roadmap | Status |
|---|---|---|---|---|---|---|---|---|
| DASH-01 | Must | Overview Dashboard | analytics-service | `GET /api/v1/dashboard/overview` with per-source availability flags | PAC-05, Inline | I, E2E · T-DASH | M7 | Planned |
| DASH-02 | Must | Overview Dashboard | analytics-service ← portfolio-service | `GET /api/v1/dashboard/portfolio-summary` (provider, `asOf`) | AC-06, Inline | I, C, E2E · T-DASH | M7 | Planned |
| DASH-03 | Must | Overview Dashboard | analytics-service ← expense-service | `GET /api/v1/dashboard/cash-flow?from&to` | AC-05, Inline | U, I, E2E · T-DASH | M7 | Planned |
| DASH-04 | Must | Overview Dashboard | analytics-service | `GET /api/v1/dashboard/savings?from&to` (scope + excluded categories) | AC-05 (partial), PAC-06 | U, I, E2E · T-DASH | M7 | Planned |
| DASH-05 | Should | Overview Dashboard | analytics-service | `GET /api/v1/dashboard/trends`, `GET /api/v1/dashboard/allocation`; accessible charts | Inline | U, I, E2E, A11Y · T-DASH | M7 | Planned |
| DASH-06 | Should | Overview Dashboard | analytics-service (+ web client) | Common `from/to/filter` parameters applied consistently to all widgets | AC-05 (partial), Inline | I, E2E · T-DASH | M7 | Planned |
| DASH-07 | Should | Overview Dashboard | analytics-service | `GET /api/v1/dashboard/net-worth` with `completeness` flag (partial / complete) | Inline (+ BR-05) | U, I, E2E · T-DASH | M7 | Planned — ⚠ OQ-37 |
| DASH-08 | Must | Overview Dashboard | analytics-service | `freshness` block (source, `retrievedAt`, status) on every widget payload | AC-06 (partial), PAC-05 | I, E2E · T-DASH | M7 | Planned |

### 2.3 Portfolio Management (BRD §6.3)

| BRD ID | Pri | Business module | Candidate service | API / capability (indicative) | Acceptance | Test coverage | Roadmap | Status |
|---|---|---|---|---|---|---|---|---|
| PORT-01 | Must | Portfolio | portfolio-service + consent-service | `POST /api/v1/connections/indmoney` (initiate), provider callback, `GET /api/v1/connections/indmoney/status` | AC-18, Inline | I, C, E2E, SEC · T-PORT | M6 (gated by M0) | Planned — ⚠ OQ-06 |
| PORT-02 | Must | Portfolio | portfolio-service | Provider sync job; capability map `GET /api/v1/portfolio/capabilities` | AC-06, Inline | C, I · T-MCP-C | M6 | Planned |
| PORT-03 | Should | Portfolio | portfolio-service | `GET /api/v1/portfolio/holdings?assetType=` (only exposed categories) | AC-06, Inline | I, C, E2E · T-PORT | M6 | Planned |
| PORT-04 | Must | Portfolio | portfolio-service + analytics-service | `GET /api/v1/portfolio/summary` (invested, current, returns, P&L, method, currency, `valuationTime`, source) | AC-06, Inline | U, I, C · T-PORT | M6 | Planned — ⚠ OQ-36 |
| PORT-05 | Should | Portfolio | portfolio-service + analytics-service | `GET /api/v1/portfolio/allocation?by=asset\|instrument\|sector` ("Unclassified" bucket) | Inline | U, I · T-PORT | M6 | Planned |
| PORT-06 | Should | Portfolio | portfolio-service | `GET /api/v1/portfolio/holdings/{id}`; `?q=&filter=&page=` honouring provider pagination and rate limits | Inline | I, C, E2E · T-PORT | M6 | Planned |
| PORT-07 | Must | Portfolio | portfolio-service | `GET /api/v1/market-data/{instrumentId}` with `delayClass` (delayed / EOD / real-time) and timestamp | AC-06 (partial), PAC-07 | C, I, E2E · T-PORT | M6 | Planned — ⚠ OQ-10 |
| PORT-08 | Must | Portfolio | portfolio-service + consent-service | `DELETE /api/v1/connections/indmoney`: revoke token, stop sync, apply deletion policy | AC-07, AC-18, Inline | I, E2E, SEC · T-PORT | M6 | Planned — ⚠ OQ-38 |
| PORT-09 | Must | Portfolio (guardrail) | portfolio-service + ai-cfo-service | Read-only MCP tool allowlist; **no** execution endpoint by design | AC-08, Inline | ARCH, C, SEC, AIE · T-ARCH, T-AI-EVAL | M6, M9 | Planned |

### 2.4 Expense and Income Management (BRD §6.4)

| BRD ID | Pri | Business module | Candidate service | API / capability (indicative) | Acceptance | Test coverage | Roadmap | Status |
|---|---|---|---|---|---|---|---|---|
| EXP-01 | Must | Expenses & Income | expense-service | `POST /api/v1/transactions` (amount, date, type, category required) | AC-03, Inline | U, I, E2E · T-EXP | M3 | Planned — ⚠ OQ-25, OQ-28 |
| EXP-02 | Must | Expenses & Income | expense-service | `PATCH /api/v1/transactions/{id}`, `DELETE /api/v1/transactions/{id}` + audit event | AC-03, AC-02, Inline | U, I, E2E, SEC · T-EXP, T-SEC-ISO | M3 | Planned |
| EXP-03 | Must | Expenses & Income | expense-service | `GET/POST/PATCH/DELETE /api/v1/categories`; seeded defaults | AC-03, Inline | U, I · T-EXP | M3 | Planned — ⚠ OQ-27 |
| EXP-04 | Must | Expense Import | expense-service | `POST /api/v1/imports` → `PUT /imports/{id}/mapping` → `GET /imports/{id}/preview` → `POST /imports/{id}/commit`; `GET /imports/{id}/rejections` | AC-04, Inline | U, I, E2E · T-IMP | M4 | Planned — ⚠ OQ-29, OQ-30 |
| EXP-05 | Should | Expense Import | expense-service | Same pipeline with an XLSX parser and sheet selection | Inline | U, I, E2E · T-IMP | M4 (progressive) | Planned — ⚠ OQ-32 |
| EXP-06 | Must | Expense Import | expense-service | Duplicate detection in preview; matching-rule configuration (owner TBD) | AC-04, Inline | U, I · T-IMP | M4 | Planned — ⚠ OQ-31 |
| EXP-07 | Must | Expenses & Income | expense-service | `GET /api/v1/transactions?from&to&category&type&q&page` | PAC-08, Inline | I, E2E, PERF · T-EXP | M3 | Planned |
| EXP-08 | Must | Expenses & Income | expense-service (consumed by analytics-service) | `GET /api/v1/cash-flow/summary?period=` (deterministic aggregation) | AC-05, Inline | U, I · T-EXP | M3 | Planned — ⚠ OQ-34 |
| EXP-09 | Should | Budgets & Spending | expense-service | `GET/POST/PATCH/DELETE /api/v1/budgets`, `GET /api/v1/budgets/status` (informational) | Inline | U, I, E2E · T-BUD | M5 | Planned |
| EXP-10 | Must | Budgets & Spending | expense-service + analytics-service | `GET /api/v1/spending/breakdown`, `GET /api/v1/spending/comparison` (coverage disclosure) | PAC-09, Inline | U, I, E2E · T-BUD | M5 | Planned |
| EXP-11 | Later | Expenses & Income | expense-service (future ingestion adapter) | Extension point: transaction-source interface. **Not built in MVP.** | Inline | — | M11 | Deferred |
| EXP-12 | Should | Expenses & Income | expense-service | `GET /api/v1/transactions/export?format=` (user-scoped) | Inline | I, SEC · T-EXP | M3 | Planned — ⚠ OQ-20 |

### 2.5 Financial News and Market Intelligence (BRD §6.5)

| BRD ID | Pri | Business module | Candidate service | API / capability (indicative) | Acceptance | Test coverage | Roadmap | Status |
|---|---|---|---|---|---|---|---|---|
| NEWS-01 | Must | News & Market Intelligence | news-service | News provider adapter (MCP or REST), ingestion/cache within provider rate limits | PAC-10, Inline | C, I, RES · T-NEWS | M8 (gated by M0) | Planned — ⚠ OQ-08 |
| NEWS-02 | Must | News & Market Intelligence | news-service | `GET /api/v1/news?region=IN\|US` (headline, publisher, `publishedAt`, summary, `sourceUrl`) | AC-09, Inline | C, I, E2E · T-NEWS | M8 | Planned — ⚠ OQ-09 |
| NEWS-03 | Should | News & Market Intelligence | news-service | `GET /api/v1/news/search?q&ticker&sector&topic` | Inline | C, I · T-NEWS | M8 | Planned |
| NEWS-04 | Should | News & Market Intelligence | news-service | `GET/POST/DELETE /api/v1/watchlist` | Inline, AC-02 | I, E2E, SEC · T-NEWS | M8 | Planned — ⚠ OQ-39 |
| NEWS-05 | Must | News & Market Intelligence | news-service ← portfolio-service | `GET /api/v1/news/relevant` with `matchReason` per item | AC-10, Inline | U, I, E2E · T-NEWS | M8 | Planned — ⚠ OQ-40 |
| NEWS-06 | Should | News & Market Intelligence | news-service | Filters: `region`, `market`, `company`, `topic`, `from/to`, shared by feed and search | Inline | I, E2E · T-NEWS | M8 | Planned |
| NEWS-07 | Must | News & Market Intelligence | news-service | `publishedAt` / `eventAt` fields; recency labelling rule | AC-09 (partial), Inline | U, I · T-NEWS | M8 | Planned — ⚠ OQ-41 |
| NEWS-08 | Could | News & Market Intelligence | news-service | Story clustering / deduplication | Inline | U, I · T-NEWS | M8 (optional) | Planned |
| NEWS-09 | Could | News & Market Intelligence | news-service | `GET/POST/DELETE /api/v1/news/bookmarks` | Inline, AC-02 | I, SEC · T-NEWS | M8 (optional) | Planned |

### 2.6 AI CFO (BRD §6.6, §7)

| BRD ID | Pri | Business module | Candidate service | API / capability (indicative) | Acceptance | Test coverage | Roadmap | Status |
|---|---|---|---|---|---|---|---|---|
| AI-01 | Must | AI CFO | ai-cfo-service | `POST /api/v1/ai/conversations`, `POST /api/v1/ai/conversations/{id}/messages`; server-side identity injection | AC-11, Inline | I, E2E, SEC · T-AI | M9 | Planned |
| AI-02 | Must | AI CFO | ai-cfo-service | Spring AI ChatClient + user-scoped tools; "unavailable" handling | AC-11, AC-13, Inline | I, AIE · T-AI-EVAL | M9 | Planned |
| AI-03 | Must | AI CFO | ai-cfo-service → portfolio-service, analytics-service | Tools: `getPortfolioSummary`, `listHoldings`, `getAllocation` | AC-11, Inline | I, AIE · T-AI-EVAL | M9 (needs M6) | Planned |
| AI-04 | Must | AI CFO | ai-cfo-service → expense-service, analytics-service | Tools: `listTransactions`, `calculateTotals`, `categoryBreakdown`, `comparePeriods`, `getBudgetStatus` | AC-11, Inline | I, AIE · T-AI-EVAL | M9 | Planned |
| AI-05 | Must | AI CFO | ai-cfo-service → news-service | Tools: `searchNews`, `getArticleMetadata`, `matchNewsToHoldings` | AC-12, AC-10, Inline | I, AIE · T-AI-EVAL | M9 (needs M8) | Planned |
| AI-06 | Must | AI CFO | ai-cfo-service | Multi-tool orchestration; structured response with `sources[]` and `calculations[]` | PAC-11, AC-11/AC-12 (partial) | I, AIE · T-AI-EVAL | M9 | Planned |
| AI-07 | Must | AI CFO (Memory) | ai-cfo-service | `GET/DELETE /api/v1/ai/conversations[/{id}]`; `GET/POST/PATCH/DELETE /api/v1/ai/memory`; memory on/off setting | AC-14, PAC-17, Inline | I, E2E, SEC · T-AI, T-SEC-ISO | M9 | Planned — ⚠ OQ-42, OQ-43 |
| AI-08 | Later | AI CFO | ai-cfo-service + analytics-service | Periodic report generation | Inline | — | M11 | Deferred |
| AI-09 | Later | AI CFO | analytics-service + ai-cfo-service | Explainable anomaly rules | Inline | — | M11 | Deferred |
| AI-10 | Should | AI CFO | ai-cfo-service | Prompt policy for educational explanations with a non-advice disclaimer | Inline | AIE · T-AI-EVAL | M9 | Planned — ⚠ OQ-46 |
| AI-11 | Must | AI CFO / Analytics | analytics-service (exposed as AI tools) | Tools: `calculateReturns`, `savingsRate`, `allocationPercentages`, `cashFlow` | AC-17, Inline | U, I, AIE · T-AI-EVAL | M9 (calc library from M3/M5/M6) | Planned — ⚠ OQ-49 |
| AI-12 | Must | AI CFO (guardrail) | ai-cfo-service | Guardrail advisor + output policy check (no directive trade advice) | AC-08 (partial), PAC-12 | AIE, SEC · T-AI-EVAL | M9 | Planned — ⚠ OQ-46 |
| AI-13 | Must | AI CFO | ai-cfo-service | `clarification` response type in the response contract | PAC-13 | AIE · T-AI-EVAL | M9 | Planned |
| AI-14 | Must | AI CFO | ai-cfo-service | Response contract: citations, data timestamps, uncertainty labels | AC-12, Inline | I, AIE, E2E · T-AI-EVAL | M9 | Planned |
| AI-15 | Must | AI CFO | ai-cfo-service | Tool error envelope; `partial=true` and `failedSources[]` | AC-13, Inline | I, RES, AIE · T-AI-EVAL, T-RES | M9 | Planned |
| AI-16 | Must | AI CFO (guardrail) | ai-cfo-service | Tool registry/allowlist; per-tool timeouts; max tool calls per turn; no SQL, code or open network | PAC-14, AC-08 (partial) | ARCH, SEC, RES · T-ARCH | M9 | Planned — ⚠ OQ-45 |

### 2.7 INDmoney MCP Integration (BRD §8.1)

| BRD ID | Pri | Business module | Candidate service | API / capability (indicative) | Acceptance | Test coverage | Roadmap | Status |
|---|---|---|---|---|---|---|---|---|
| MCP-01 | Must | Portfolio Integration | portfolio-service | MCP tool discovery (`tools/list`) at startup, versioned capability matrix document | PAC-15, Inline | C · T-MCP-C | **M0** → M6 | Planned |
| MCP-02 | Must | Portfolio Integration / Consent | portfolio-service + consent-service | Provider auth/consent flow; encrypted token broker; tokens never reach the client or logs | AC-15, AC-18, Inline | I, SEC · T-MCP-C, T-SEC-SECRETS | M0 → M6 | Planned — ⚠ OQ-06 |
| MCP-03 | Must | Portfolio Integration | portfolio-service | Scope enforcement + read-only tool allowlist | AC-02, AC-08, Inline | C, SEC, ARCH · T-MCP-C, T-ARCH | M6 | Planned |
| MCP-04 | Must | Portfolio Integration | portfolio-service | Anti-corruption mapper from provider payload to canonical Holding / Instrument / Snapshot / MarketDataPoint with provenance | AC-06, Inline | U, C · T-MCP-C | M6 | Planned |
| MCP-05 | Must | Portfolio Integration | portfolio-service (+ `libs/` resilience standards) | Timeout, bounded retry, rate-limit and circuit-breaker policies | PAC-16, AC-16 (partial) | RES · T-RES | M6 | Planned |
| MCP-06 | Must | Portfolio Integration | portfolio-service | `GET /api/v1/connections/{provider}/status` (connected / stale / error, last refresh) | AC-06, Inline | I, E2E · T-PORT | M6 | Planned — ⚠ OQ-35 |
| MCP-07 | Must | Portfolio Integration | portfolio-service + consent-service | `DELETE /api/v1/connections/{provider}` → revoke, stop calls, cleanup | AC-07, Inline | I, SEC · T-PORT | M6 | Planned — ⚠ OQ-38 |

---

## 3. Business rules traceability

| BRD ID | Business module | Candidate service(s) | Enforcement capability | Acceptance | Test coverage | Roadmap |
|---|---|---|---|---|---|---|
| BR-01 | Cross-cutting (Security) | All services (`api-gateway` + `libs/` JWT context + `ai-cfo-service` tool guard) | Object-level ownership checks on every repository and service path; identity from the server context only | AC-02, AC-11, AC-14 | SEC, I, AIE · T-SEC-ISO | M1 onward (every module) |
| BR-02 | Portfolio | portfolio-service, ai-cfo-service | Read-only scopes; MCP allowlist; no execution endpoints | AC-08 | ARCH, C, AIE · T-ARCH | M6, M9 |
| BR-03 | Consent & Connections | consent-service | ConsentRecord before connection; revocation stops calls | AC-07, AC-18 | I, E2E · T-CONSENT | M2, M6 |
| BR-04 | Portfolio | portfolio-service | Provenance fields on the canonical model | AC-06 | U, C · T-MCP-C | M6 |
| BR-05 | Dashboard / AI | analytics-service, ai-cfo-service | Net-worth completeness flag; AI labelling | AC-13 | U, AIE · T-DASH, T-AI-EVAL | M7, M9 |
| BR-06 | Expenses | expense-service, analytics-service | Aggregation over committed transactions by transaction date and period | AC-05 | U, I · T-EXP | M3, M7 |
| BR-07 | Expense Import | expense-service | Two-step import (preview, then commit) | AC-04 | I, E2E · T-IMP | M4 |
| BR-08 | Expense Import | expense-service | Documented duplicate-matching rule | AC-04 | U, I · T-IMP | M4 |
| BR-09 | Analytics / AI | analytics-service, ai-cfo-service | Deterministic calculation library exposed as tools | AC-17 | U, AIE · T-AI-EVAL | M3, M5, M6, M9 |
| BR-10 | AI CFO | ai-cfo-service (+ web client) | Retrieved / calculated / inferred labels in the response contract | AC-12, AC-13 | AIE, E2E · T-AI-EVAL | M9 |
| BR-11 | News / AI | news-service, ai-cfo-service | `matchReason`; no-causality guardrail | AC-10 | U, AIE · T-NEWS, T-AI-EVAL | M8, M9 |
| BR-12 | AI / Portfolio | ai-cfo-service, portfolio-service | Capability map; "unavailable ≠ zero" handling | AC-06, AC-13 | C, AIE · T-AI-EVAL | M6, M9 |
| BR-13 | AI CFO | ai-cfo-service | Guardrail advisor; refusal evaluation cases | AC-08, PAC-12 | AIE · T-AI-EVAL | M9 |
| BR-14 | Cross-cutting | `libs/` + all services | UTC storage; display in the profile time zone (`LocalDate` proposed for transaction dates) | AC-05 | U · T-EXP, T-DASH | M1, M3 |
| BR-15 | Cross-cutting | `libs/`, analytics-service | Money type (`BigDecimal`) with ISO currency; sourced FX with timestamp | — (no formal AC) | U · T-DASH | M3, M7 — ⚠ OQ-12 |
| BR-16 | Cross-cutting (Resilience) | All | Module isolation; circuit breakers; no runtime dependency of expenses on external providers | AC-16 | RES, E2E · T-RES | M3 onward, verified in M10 |

---

## 4. NFR and supporting-statement traceability (grouped)

| Keys | Theme | Candidate service(s) | Capability | Acceptance / DoD | Test coverage | Roadmap |
|---|---|---|---|---|---|---|
| A-SEC-01–06 | AuthN/AuthZ hardening | identity-service, api-gateway, all services (`libs/`) | Spring Security JWT/JWKS verification, edge header stripping, rate limiting, brute-force protection | AC-01, AC-02, A-DOD-03 | SEC · T-IAM, T-SEC-ISO | M1 |
| A-SEC-07–12 | Data protection | api-gateway, consent-service, all services (`libs/`) | TLS, encryption at rest, KMS for tokens, log redaction, backups | AC-15, A-DOD-04 | SEC · T-SEC-SECRETS | M1, M2, M10 |
| A-SEC-13–18 | Consent and user controls | consent-service, identity-service, ai-cfo-service | Consent UX and records; disconnect explanation; export/deletion; memory controls | AC-14, AC-18 | E2E · T-CONSENT, T-DATA-RIGHTS | M2, M9, M10 |
| A-SEC-19–25, A-TOOL-01/02, A-AIR-01–08 | AI safeguards | ai-cfo-service | Tool allowlist, schema validation, output validation, prompt-injection defence | AC-08, AC-11–AC-13, AC-17, PAC-18 | AIE, SEC, ARCH · T-AI-EVAL, T-ARCH | M9 |
| A-SEC-26 | Compliance review | — (governance) | Legal/compliance sign-off | Launch gate | Review checklist | M10 |
| A-MCS-01–07 | MCP security | portfolio-service, news-service | User-scoped sessions, encrypted tokens, endpoint pinning, limits, audit | AC-15, AC-08 | SEC, C, RES · T-MCP-C | M6, M8 |
| A-MEM-01–05 | AI memory model | ai-cfo-service | Conversation store; approved memory; live retrieval | AC-14 | I, SEC · T-AI | M9 |
| A-ORC-01–05 | Model orchestration | ai-cfo-service | Configurable model; versioned prompts and tool schemas | AC-15 | I · T-AI | M0, M9 |
| A-DQ-01–07 | Data quality and provenance | All data-owning services | Decimal money, ISO currency, TZ-aware timestamps, provenance, batch metadata | AC-05, AC-06 | U, I | M1–M8 |
| A-IMP-01–08 | Import validation | expense-service | File validation, mapping, locale parsing, rejection report | AC-04 | U, I, E2E · T-IMP | M4 |
| A-NMC-01–05 | News provider controls | news-service | Licensing-aware storage; normalisation; untrusted-content handling | AC-09, PAC-18 | C · T-NEWS | M0, M8 |
| A-ERR-01–11 | Error handling | All | Defined degraded states; correlation IDs; safe messages | AC-13, AC-16, A-DOD-05 | RES, E2E · T-RES | Every module |
| A-NFR-01, 03 | Performance and scalability | All | Caching, pagination, bounded queries | Targets TBD (OQ-05) | PERF | M10 |
| A-NFR-02, 04, 12 | Availability, reliability, recoverability | All services, api-gateway | SLOs, circuit breakers, RabbitMQ DLQ/outbox, backups and restore drills | Targets TBD (OQ-05) | RES, restore drill | M10 |
| A-NFR-05, 06 | Security and privacy programme | All | SAST/SCA/secret scanning, penetration test, privacy workflows | A-DOD-03/04 | SEC | M1 (CI), M10 |
| A-NFR-07, 08, A-UX-01–08 | Accessibility, compatibility, UX | Web client | WCAG 2.2 AA, responsive layouts, state patterns | A-DOD-08 | A11Y, E2E | Every UI module |
| A-NFR-09 | Maintainability | All | Module boundaries, OpenAPI, code review | A-DOD-06 | ARCH · T-ARCH | M1 onward |
| A-NFR-10, A-OBS-01–06 | Observability | api-gateway + all services (`libs/` OTel/redaction) | Structured logs, metrics, tracing, correlation IDs, redaction | A-DOD-07 | I · T-SEC-SECRETS | M1 onward |
| A-NFR-11, 13 | Data integrity, i18n | `libs/` + all data-owning services | Money (`BigDecimal`), ISO currency and time types; locale formatting | — | U | M1, M3 |
| A-PA-01–06 | Product analytics | Web client + `api-gateway` / telemetry | Privacy-minimised event tracking | — | Review | M10 — ⚠ OQ-52 |
| A-AIQ-01–04 | AI quality evaluation | ai-cfo-service | Evaluation harness and review process | Phase 4 exit (thresholds TBD, OQ-44) | AIE · T-AI-EVAL | M0 (seed), M9 |

---

## 5. Reverse trace: acceptance criteria → requirements → test suites

| AC | Requirements verified | Primary test suites | Roadmap |
|---|---|---|---|
| AC-01 | IAM-01, IAM-02, IAM-03 | T-IAM | M1 |
| AC-02 | BR-01, IAM-04, IAM-07, EXP-02, NEWS-04, NEWS-09, AI-07, MCP-03 | T-SEC-ISO | M1 → every module |
| AC-03 | EXP-01, EXP-02, EXP-03 | T-EXP | M3 |
| AC-04 | EXP-04, EXP-06, BR-07, BR-08 | T-IMP | M4 |
| AC-05 | DASH-03, DASH-04, DASH-06, EXP-08, BR-06, BR-14 | T-EXP, T-DASH | M3, M7 |
| AC-06 | DASH-02, DASH-08, PORT-02, PORT-03, PORT-04, PORT-07, MCP-04, MCP-06, BR-04, BR-12 | T-PORT, T-MCP-C, T-DASH | M6, M7 |
| AC-07 | PORT-08, MCP-07, BR-03 | T-PORT | M6 |
| AC-08 | PORT-09, BR-02, BR-13, AI-12, AI-16, MCP-03 | T-ARCH, T-AI-EVAL | M6, M9 |
| AC-09 | NEWS-02, NEWS-07 | T-NEWS | M8 |
| AC-10 | NEWS-05, BR-11, AI-05 | T-NEWS, T-AI-EVAL | M8, M9 |
| AC-11 | AI-01, AI-02, AI-03, AI-04, AI-06, BR-01 | T-AI, T-AI-EVAL | M9 |
| AC-12 | AI-05, AI-06, AI-14, BR-10 | T-AI-EVAL | M9 |
| AC-13 | AI-02, AI-15, BR-05, BR-10, BR-12 | T-AI-EVAL, T-RES | M9 |
| AC-14 | AI-07, BR-01 | T-AI, T-SEC-ISO | M9 |
| AC-15 | MCP-02, A-ORC-01, A-SEC-08–10 | T-SEC-SECRETS | M2, M6, M9 |
| AC-16 | BR-16, MCP-05 | T-RES | M3 → M10 |
| AC-17 | AI-11, BR-09 | T-AI-EVAL (+ calculation unit tests) | M9 |
| AC-18 | IAM-07, PORT-01, PORT-08, MCP-02, BR-03 | T-CONSENT, T-PORT | M2, M6 |

---

## 6. Coverage summary and gaps

| Metric | Count | Detail |
|---|---:|---|
| BRD functional requirements traced | 68 / 68 | Every IAM, DASH, PORT, EXP, NEWS, AI and MCP ID is mapped. |
| BRD business rules traced | 16 / 16 | BR-01–BR-16. |
| BRD acceptance criteria traced | 18 / 18 | AC-01–AC-18 each map to at least one requirement and test suite. |
| **Must** FRs fully covered by a formal AC | 31 / 50 | — |
| **Must** FRs only partially covered by a formal AC | 10 / 50 | IAM-03, DASH-04, DASH-08, PORT-07, NEWS-07, AI-06, AI-07, AI-12, AI-16, MCP-05 |
| **Must** FRs with **no** formal AC | 9 / 50 | IAM-04, IAM-05, IAM-06, DASH-01, EXP-07, EXP-10, NEWS-01, AI-13, MCP-01. PAC-01–PAC-18 proposed to close the gaps. |
| Business rules with no formal AC | 1 | BR-15 (currency/FX), also blocked by OQ-12. |
| Requirements deferred (Later) | 3 | EXP-11, AI-08, AI-09 → M11 |
| Requirements gated by an external validation spike (M0) | 18 | PORT-01–09, MCP-01–07, NEWS-01, AI-03 (indirectly), plus their dependants |
| FRs referencing at least one open question | 44 / 68 | Flagged in [functional-requirements.md](functional-requirements.md). The 25 with the biggest delivery impact carry ⚠ in the Status column above. |

> [!WARNING]
> **Biggest traceability risk:** 17 Must requirements (PORT-01/02/04/07/08/09, MCP-01–07, NEWS-01, NEWS-02, NEWS-05, NEWS-07) depend on external providers that have **not yet been validated or selected**. If the INDmoney spike fails ([R-11](open-questions.md#32-additional-risks-identified-by-the-analyst)), the PORT and MCP rows must be re-baselined with the product owner, not quietly dropped.
