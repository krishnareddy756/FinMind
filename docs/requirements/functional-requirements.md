# FinMind — Functional Requirements

| Field | Value |
|---|---|
| Source | `FinMind_Business_Requirements_Document_v1.0.docx` (BRD v1.0, 10 Dec 2026, status: *Baseline draft*, sign-off **pending**) |
| Document type | Requirements analysis (Phase 0 — BRD analysis & discovery) |
| Status | Draft for product-owner review |
| Prepared | 10 Dec 2026 |

---

## 1. Conventions

| Marker | Meaning |
|---|---|
| **BRD ID** (e.g. `IAM-01`) | Original BRD identifier, preserved unchanged. |
| **Requirement text** | Quoted verbatim from the BRD. The wording has not been changed. |
| **BRD acceptance / notes** | Verbatim from the BRD "Acceptance / notes" column. Each requirement must meet these conditions. |
| **Priority** | As in the BRD: Must / Should / Could / Later. |
| **Release** | Analyst classification from BRD §5.1, §5.2, §5.3 and §6.7: `MVP` = BRD explicitly in MVP · `MVP-target` = Should/Could listed in §5.1, launch-blocker status unconfirmed (see [OQ-56](open-questions.md#oq-56)) · `Post-MVP` = BRD priority "Later". |
| `A-xxx-nn` | **Analyst reference key.** Some BRD requirement text has no ID (narrative bullets in §7, §8, §11, §12, §14, §15). We give these statements a key only so they can be traced. **The key adds no new requirement.** |
| ⚠ `OQ-nn` | The requirement has an ambiguity or missing information, logged in [open-questions.md](open-questions.md). |
| *[Assumption]* | Analyst assumption that is **not** confirmed by the BRD. |

### 1.1 Requirement inventory

| Module (BRD §) | Prefix | Must | Should | Could | Later | Total |
|---|---|---:|---:|---:|---:|---:|
| Identity, Authentication & Profile (§6.1) | IAM | 7 | 0 | 0 | 0 | 7 |
| Financial Overview Dashboard (§6.2) | DASH | 5 | 3 | 0 | 0 | 8 |
| Portfolio Management (§6.3) | PORT | 6 | 3 | 0 | 0 | 9 |
| Expense & Income Management (§6.4) | EXP | 8 | 3 | 0 | 1 | 12 |
| Financial News & Market Intelligence (§6.5) | NEWS | 4 | 3 | 2 | 0 | 9 |
| AI CFO — Conversational Assistant (§6.6) | AI | 13 | 1 | 0 | 2 | 16 |
| INDmoney MCP Integration (§8.1) | MCP | 7 | 0 | 0 | 0 | 7 |
| **Total** | | **50** | **13** | **2** | **3** | **68** |

Business rules `BR-01`–`BR-16` are in [business-rules.md](business-rules.md). Acceptance criteria `AC-01`–`AC-18` are in [acceptance-criteria.md](acceptance-criteria.md).

### 1.2 Product boundaries (confirmed by BRD and by the project brief)

| Boundary | BRD source | Status |
|---|---|---|
| Responsive web application first. Mobile comes later as a client of the same backend APIs. | Doc control, §1, §5.2, §17, §21 | Confirmed |
| Investment data is strictly read-only. No trade, redemption, transfer or execution. | §1, §2.2, PORT-09, BR-02, §21 | Confirmed |
| No automated buy/sell recommendations. | §1, AI-12, BR-13, §21 | Confirmed |
| Expenses are entered manually or imported from CSV. Excel import is a progressive "Should" (EXP-05). | §5.1, EXP-01/04/05 | Confirmed |
| Financial news covers India and the US. | §5.1, NEWS-01 | Confirmed |
| Google Gemini Developer API, accessed through Spring AI. | Doc control, §7.1, Appendix A | Confirmed (exact model is open: [OQ-13](open-questions.md#oq-13)) |
| INDmoney MCP provides supported, read-only financial data. | §5.1, §8.1 | Confirmed *intent*. Compatibility is **unvalidated** ([OQ-06](open-questions.md#oq-06)). |
| Persistent conversation history and user-approved financial memory. | §5.1, AI-07, §7.3 | Confirmed (approval mechanism is open: [OQ-42](open-questions.md#oq-42)) |
| Automatic bank/transaction retrieval is **not** in MVP. | §5.3, EXP-11, §8.3 | Confirmed (Later) |

---

## 2. Identity, Authentication and User Profile (BRD §6.1)

*Purpose (BRD): establish a secure user identity and maintain the settings required to personalise the product.*

| BRD ID | Requirement (verbatim) | Priority | BRD acceptance / notes (verbatim) | Release | Analyst flags |
|---|---|---|---|---|---|
| IAM-01 | Allow account registration using email and password. | Must | Validate email, enforce password policy and verify email before enabling sensitive integrations. | MVP | Password policy is not defined. MFA is not mentioned ([OQ-17](open-questions.md#oq-17)). "Sensitive integrations" is not defined ([OQ-19](open-questions.md#oq-19)). Email delivery provider is not named ([OQ-15](open-questions.md#oq-15)). |
| IAM-02 | Allow sign-in using Google OAuth. | Must | Use a secure OAuth/OIDC flow; link identities only after verified ownership. | MVP | Rules for linking a password account and a Google account with the same email are not defined ([OQ-18](open-questions.md#oq-18)). |
| IAM-03 | Support sign-out and session revocation. | Must | User can end current and other sessions where supported. | MVP | Depends on the token strategy ([OQ-03](open-questions.md#oq-03)). The scope of "where supported" is unclear. |
| IAM-04 | Allow users to manage profile, display name, locale, time zone and preferred currency. | Must | Defaults may be inferred from selected locale but remain editable. | MVP | Supported locales, languages and currencies are not listed ([OQ-47](open-questions.md#oq-47), [OQ-12](open-questions.md#oq-12)). |
| IAM-05 | Provide account recovery and email verification workflows. | Must | Recovery tokens are single-use and time-limited. | MVP | Token lifetime is not specified ([OQ-17](open-questions.md#oq-17)). |
| IAM-06 | Allow account deletion and data export requests. | Must | Deletion and retention behaviour must be documented and auditable. | MVP | Export scope, format and turnaround are undefined ([OQ-20](open-questions.md#oq-20)). Hard vs soft deletion and legal retention are undefined ([OQ-21](open-questions.md#oq-21), [OQ-22](open-questions.md#oq-22)). |
| IAM-07 | Support user-specific consent and connected-provider settings. | Must | Consent is provider- and purpose-specific. | MVP | Consent to the platform's own Terms/Privacy Policy is not specified ([OQ-23](open-questions.md#oq-23)). |

**Supporting BRD statements without IDs (§12.1 Authentication and authorisation):**

| Key | BRD statement (summarised faithfully) | Source |
|---|---|---|
| A-SEC-01 | Use Spring Security with secure session/token handling and role-based access where appropriate. | §12.1 |
| A-SEC-02 | Support email/password and Google OAuth/OIDC. | §12.1 |
| A-SEC-03 | Enforce object-level user ownership checks in every service and repository access path. | §12.1 |
| A-SEC-04 | Use secure password hashing; never store plaintext passwords. | §12.1 |
| A-SEC-05 | Apply CSRF, CORS, secure cookie, rate-limit and brute-force protections appropriate to the selected authentication pattern. | §12.1 |
| A-SEC-06 | Use least-privilege service identities and secrets. | §12.1 |

> Roles: "role-based access where appropriate" (§12.1) is the only mention of roles. The BRD defines **no admin, support or operator persona** and no back-office requirement ([OQ-24](open-questions.md#oq-24)).

---

## 3. Financial Overview Dashboard (BRD §6.2)

*Purpose (BRD): provide a concise summary of the user's financial position from available and authorised sources.*

| BRD ID | Requirement (verbatim) | Priority | BRD acceptance / notes (verbatim) | Release | Analyst flags |
|---|---|---|---|---|---|
| DASH-01 | Display a consolidated overview of available financial information. | Must | Only show values supported by data; indicate missing or disconnected sources. | MVP | — |
| DASH-02 | Display portfolio value and performance where provider data supports it. | Must | Show provider and last-updated timestamp. | MVP | "Performance" is not defined (absolute return, XIRR, CAGR?) ([OQ-36](open-questions.md#oq-36)). Consolidating INR and USD requires FX ([OQ-12](open-questions.md#oq-12)). |
| DASH-03 | Display recorded monthly income, expenses and net cash flow. | Must | Derived from the user's recorded/imported transactions. | MVP | The boundaries of "monthly" are undefined (calendar month? user time zone?) ([OQ-34](open-questions.md#oq-34)). |
| DASH-04 | Display savings as income less expenses for a selected period. | Must | Clearly label calculation scope and excluded categories if any. | MVP | Which categories are excluded, and how transfers and investment contributions are treated, is undefined ([OQ-25](open-questions.md#oq-25), [OQ-26](open-questions.md#oq-26)). |
| DASH-05 | Display charts for income/expense trends and portfolio allocation where data exists. | Should | Charts include date range, currency and data freshness. | MVP-target | Portfolio *trend* depends on how much history is available and stored ([OQ-07](open-questions.md#oq-07)). |
| DASH-06 | Allow users to select date ranges and relevant filters. | Should | All dashboard components reflect selected filters consistently. | MVP-target | "Relevant filters" are not enumerated. |
| DASH-07 | Distinguish assets, liabilities and net worth components. | Should | Do not imply complete net worth if liabilities or assets are not connected/entered. | MVP-target | ⚠ **Gap:** no BRD requirement says how liabilities or non-provider assets are captured. The phrase "connected/entered" implies manual entry, but no FR defines it ([OQ-37](open-questions.md#oq-37)). |
| DASH-08 | Show data source and last refresh status for key widgets. | Must | Avoid implying real-time data if provider refresh is delayed. | MVP | "Key widgets" are not enumerated. *[Assumption]* This applies to every widget that shows provider-derived data. |

---

## 4. Portfolio Management (BRD §6.3)

*Purpose (BRD): provide read-only visibility into supported investment holdings and market information.*

| BRD ID | Requirement (verbatim) | Priority | BRD acceptance / notes (verbatim) | Release | Analyst flags |
|---|---|---|---|---|---|
| PORT-01 | Allow users to initiate and manage a supported INDmoney connection. | Must | Only after provider compatibility, authentication and permission validation. | MVP | **Gated by the Phase 0 spike** ([OQ-06](open-questions.md#oq-06)). |
| PORT-02 | Retrieve all available authorised portfolio and market data exposed by the integration. | Must | Maintain a capability map; unavailable fields are not fabricated. | MVP | Scope depends on MCP-01 discovery ([OQ-07](open-questions.md#oq-07)). |
| PORT-03 | Display supported Indian and US stocks, mutual funds, SIPs and holdings. | Should | Only categories actually exposed by the provider are displayed. | MVP-target | — |
| PORT-04 | Display invested value, current value, returns and profit/loss where supplied or safely calculable. | Must | Show calculation method, currency, valuation timestamp and source. | MVP | Calculation methods are not specified ([OQ-36](open-questions.md#oq-36)). |
| PORT-05 | Display asset, instrument and sector allocation when data permits. | Should | Unknown classifications remain unclassified. | MVP-target | Source of sector classification is unknown ([OQ-11](open-questions.md#oq-11)). |
| PORT-06 | Provide holding-level detail and search/filter. | Should | Respect provider pagination and rate limits. | MVP-target | — |
| PORT-07 | Display market data and relevant timestamps. | Must | Distinguish delayed, end-of-day and real-time data. | MVP | Market data for watchlist instruments the user does not hold has no confirmed source ([OQ-10](open-questions.md#oq-10)). |
| PORT-08 | Allow disconnecting the provider and revoking access. | Must | Stop future retrieval and follow documented token/data deletion policy. | MVP | The deletion policy is not yet documented ([OQ-38](open-questions.md#oq-38)). |
| PORT-09 | Prevent trade, redemption, transfer or other investment execution. | Must | No write-capable investment tool is exposed to the AI or UI. | MVP | Negative requirement. Must be verified by tests ([AC-08](acceptance-criteria.md#ac-08)). |

> ⚠ **Not specified:** manual entry of holdings for users who do not connect INDmoney. The BRD lists no such requirement, so it is treated as **out of scope** until confirmed ([OQ-37](open-questions.md#oq-37)).

---

## 5. Expense and Income Management (BRD §6.4)

*Purpose (BRD): allow users to build a useful record of cash inflows and outflows.*

| BRD ID | Requirement (verbatim) | Priority | BRD acceptance / notes (verbatim) | Release | Analyst flags |
|---|---|---|---|---|---|
| EXP-01 | Allow manual creation of income and expense transactions. | Must | Amount, date, transaction type and category are required. | MVP | The set of transaction types (only income/expense? transfer? refund?) is undefined ([OQ-25](open-questions.md#oq-25)). Currency is a field in §9.3 and §11 but is not in this required list ([OQ-28](open-questions.md#oq-28)). |
| EXP-02 | Allow users to edit and delete their own transactions. | Must | Changes are auditable; deletion follows retention policy. | MVP | Retention policy is undefined ([OQ-22](open-questions.md#oq-22)). |
| EXP-03 | Support configurable categories and optional notes/merchant fields. | Must | Default categories include housing, food, transport, shopping, utilities, entertainment, healthcare and other. | MVP | Default **income** categories are not listed. Rules for deleting or reassigning categories are not defined ([OQ-27](open-questions.md#oq-27)). |
| EXP-04 | Support CSV import with field mapping and preview. | Must | Validate rows before import; show accepted, rejected and duplicate candidates. | MVP | File limits, encodings and sign conventions are undefined ([OQ-29](open-questions.md#oq-29)). The partial-commit policy needs clarifying ([OQ-30](open-questions.md#oq-30)). |
| EXP-05 | Support Excel import in a progressive release. | Should | Supported file types, sheet selection, column mapping and size limits must be specified. | MVP-target (progressive) | The BRD itself says the specification is missing ([OQ-32](open-questions.md#oq-32)). |
| EXP-06 | Prevent duplicate imports where practical. | Must | Use configurable duplicate matching; never silently discard ambiguous records. | MVP | The default rule, and whether the user or an admin configures it, are undefined ([OQ-31](open-questions.md#oq-31)). |
| EXP-07 | Show transaction history with date, category and type filters. | Must | Pagination and search should be supported. | MVP | — |
| EXP-08 | Calculate monthly income, expenses and net cash flow. | Must | Calculations use transaction date and selected reporting period. | MVP | Period definition: [OQ-34](open-questions.md#oq-34). Multi-currency totals: [OQ-28](open-questions.md#oq-28). |
| EXP-09 | Allow users to set monthly category or overall budgets. | Should | Budget status is informational and does not move money. | MVP-target ("Basic budgets", §5.1) | Rollover, alerts and notifications are not specified ([OQ-33](open-questions.md#oq-33)). |
| EXP-10 | Show spending breakdown and month-over-month comparisons. | Must | Comparisons disclose incomplete periods and data coverage. | MVP | How an "incomplete period" is detected is undefined ([OQ-34](open-questions.md#oq-34)). |
| EXP-11 | Allow future integration for automatic transaction retrieval. | Later | Requires validated provider, explicit consent and secure ingestion. | Post-MVP | Design should keep an extension point. Do not implement now ([OQ-16](open-questions.md#oq-16)). |
| EXP-12 | Support export of user-entered/imported transactions. | Should | Export is scoped to the authenticated user. | MVP-target | Format is undefined ([OQ-20](open-questions.md#oq-20)). |

**Supporting BRD statements without IDs (§11.2 Import validation, §9.3 journey):**

| Key | BRD statement | Source |
|---|---|---|
| A-IMP-01 | File extension and content type validation; file-size and row-count limits. | §11.2 |
| A-IMP-02 | Column mapping for date, description/merchant, amount, debit/credit or transaction type, currency and category. | §11.2 |
| A-IMP-03 | Date and numeric parsing with locale-aware handling. | §11.2 |
| A-IMP-04 | Reject malformed rows and show actionable validation messages. | §11.2 |
| A-IMP-05 | Preview before commit and record the import batch. | §11.2 |
| A-IMP-06 | Idempotency/deduplication rules should be documented and user-visible. | §11.2 |
| A-IMP-07 | User confirms import; accepted rows are saved and rejected rows are downloadable/reviewable. | §9.3 step 5 |
| A-IMP-08 | Dashboard and expense analytics refresh from committed records. | §9.3 step 6 |

**Future integrations (§8.3, Later):** A-AGG-01..04. Validate provider identity, scope, institutions, consent artefacts, revocation, refresh and retention. Complete legal, security and privacy review. Provide manual and file alternatives. Never collect bank passwords, OTPs or secrets outside an approved provider flow. *These constrain EXP-11 only and are not MVP work.*

---

## 6. Financial News and Market Intelligence (BRD §6.5)

*Purpose (BRD): provide relevant India and US financial news and connect stories to user interests and holdings when reliable entity matching is possible.*

| BRD ID | Requirement (verbatim) | Priority | BRD acceptance / notes (verbatim) | Release | Analyst flags |
|---|---|---|---|---|---|
| NEWS-01 | Retrieve financial news from configured provider(s) for India and US coverage. | Must | Provider terms, source coverage and rate limits are respected. | MVP | **No provider selected.** Whether it must be an MCP server or a REST API is open ([OQ-08](open-questions.md#oq-08)). |
| NEWS-02 | Display headline, publisher, publication time, summary and original source link. | Must | Preserve original attribution and link. | MVP | Source of the summary (provider-supplied or AI-generated) and licensing are open ([OQ-09](open-questions.md#oq-09)). |
| NEWS-03 | Support search by company, ticker, sector and topic where provider supports it. | Should | Search terms and matching logic are transparent. | MVP-target | — |
| NEWS-04 | Allow users to maintain a watchlist. | Should | Watchlist is user-specific. | MVP-target | ⚠ NEWS-05 (Must) depends on this Should item ([OQ-39](open-questions.md#oq-39)). |
| NEWS-05 | Highlight news potentially relevant to holdings/watchlist. | Must | Show why the item was matched; avoid asserting causality. | MVP | Matching approach and confidence threshold are undefined ([OQ-40](open-questions.md#oq-40)). Needs entity reference data ([OQ-11](open-questions.md#oq-11)). |
| NEWS-06 | Filter by region, market, company, topic and date. | Should | Filters should be consistent across feed and search. | MVP-target | — |
| NEWS-07 | Identify publication time and, where available, event time. | Must | Do not describe older stories as breaking news. | MVP | The age threshold for "breaking" is undefined ([OQ-41](open-questions.md#oq-41)). |
| NEWS-08 | Provide duplicate/story-cluster handling where feasible. | Could | Do not merge distinct updates into one misleading story. | MVP-optional | — |
| NEWS-09 | Allow users to save/bookmark articles. | Could | Saved items are private to the user. | MVP-optional | — |

**Supporting BRD statements (§8.2 Financial News MCP):**

| Key | BRD statement | Source |
|---|---|---|
| A-NMC-01 | Define provider selection, supported markets, search capabilities, article metadata and licensing/redistribution terms before implementation. | §8.2 |
| A-NMC-02 | Prefer source URLs and metadata over storing full copyrighted article text. | §8.2 |
| A-NMC-03 | Store only permitted summaries/metadata and maintain attribution. | §8.2 |
| A-NMC-04 | Normalise company names, tickers, market identifiers and publication timestamps. | §8.2 |
| A-NMC-05 | Treat retrieved content as untrusted input and defend against prompt injection. | §8.2 |

---

## 7. AI CFO — Conversational Financial Assistant (BRD §6.6, §6.7, §7)

*Purpose (BRD): let users ask natural-language questions about their own authorised financial information, recorded expenses and relevant news. Spring AI coordinates model interaction and controlled tools; deterministic calculations remain in application services.*

| BRD ID | Requirement (verbatim) | Priority | BRD acceptance / notes (verbatim) | Release | Analyst flags |
|---|---|---|---|---|---|
| AI-01 | Provide a conversational AI CFO interface. | Must | Authenticated user context is attached server-side, never trusted from client-supplied identity. | MVP | Streaming responses and feedback capture are not specified ([OQ-48](open-questions.md#oq-48)). |
| AI-02 | Answer questions about available personal financial information. | Must | Answer only from accessible data; state when information is unavailable. | MVP | — |
| AI-03 | Analyse portfolio holdings and allocation. | Must | Use retrieved values and deterministic calculations where possible. | MVP | Depends on PORT/MCP availability. |
| AI-04 | Analyse income, expenses, budgets and cash flow. | Must | Use user's recorded/imported transactions and explain the period. | MVP | — |
| AI-05 | Summarise relevant news and explain its possible relevance to holdings. | Must | Cite article/source and distinguish fact from interpretation. | MVP | — |
| AI-06 | Combine portfolio, expense and news context in one response. | Must | Show sources and calculation basis. | MVP ("bounded form", §6.7) | The limits of "bounded form" are undefined. *[Assumption]* The bound is the tool allowlist and execution limits in AI-16. |
| AI-07 | Maintain persistent conversation history and financial preferences/context. | Must | User can view, manage and delete stored conversations/context. | MVP | How memory gets approved is open ([OQ-42](open-questions.md#oq-42)). Retention, and whether history can be switched off, are open ([OQ-43](open-questions.md#oq-43)). |
| AI-08 | Generate monthly financial summaries. | Later | Requires reliable period completeness and report templates. | Post-MVP | — |
| AI-09 | Identify unusual spending patterns. | Later | Use explainable rules/statistics and avoid unsupported fraud claims. | Post-MVP | — |
| AI-10 | Explain financial concepts in plain language. | Should | Educational explanations must not be presented as personalised regulated advice. | MVP-target | Needs a legal definition of the advice boundary ([OQ-46](open-questions.md#oq-46)). |
| AI-11 | Perform supported financial calculations. | Must | Calculations are implemented and validated in backend services. | MVP | The list of "supported calculations" is not given. §7.2 offers examples only: returns, savings rate, allocation %, cash flow ([OQ-49](open-questions.md#oq-49)). |
| AI-12 | Provide personalised observations without automated buy/sell recommendations. | Must | No directive trade recommendations or transaction execution. | MVP | Needs legal review of the advice boundary ([OQ-46](open-questions.md#oq-46)). |
| AI-13 | Ask for clarification when a query is ambiguous or data is insufficient. | Must | Do not guess account, period, currency or instrument. | MVP | — |
| AI-14 | Show relevant sources, data timestamps and uncertainty. | Must | Citations/links accompany retrieved news and external facts. | MVP | — |
| AI-15 | Handle tool errors and partial results safely. | Must | Explain which source failed and avoid presenting partial results as complete. | MVP | — |
| AI-16 | Enforce tool allowlists, execution limits and timeouts. | Must | The model cannot invoke arbitrary code, SQL or unrestricted network calls. | MVP | Per-user usage and cost limits are not quantified ([OQ-45](open-questions.md#oq-45)). |

### 7.1 Supporting AI statements without IDs (BRD §7)

| Key | BRD statement | Source |
|---|---|---|
| A-ORC-01 | Google Gemini Developer API is the selected LLM provider; the Gemini API key is a server-side secret and must never be sent to the browser. | §7.1 ⚠ "The user's Gemini API key": who owns the key is ambiguous ([OQ-14](open-questions.md#oq-14)) |
| A-ORC-02 | Spring AI provides ChatClient, Gemini model integration, tool calling, Advisors and MCP client connectivity. | §7.1 |
| A-ORC-03 | AI orchestration and business calculations run inside the Spring Boot application for the initial architecture. | §7.1 ⚠ Affects the microservice decision ([OQ-01](open-questions.md#oq-01)) |
| A-ORC-04 | Provider/model names and parameters are configurable. | §7.1 |
| A-ORC-05 | Prompts, tool schemas and model settings are versioned and reviewed. | §7.1 |
| A-TOOL-01 | Tool families: Portfolio (read-only, user-scoped), Expense (user-scoped), News (read-only external), Analytics (deterministic tested Java), Profile/context (minimum necessary, user-scoped). | §7.2 |
| A-TOOL-02 | Before running a tool, the backend validates the user, permission, input schema, tool allowlist, limits and result. The model never receives database credentials or unrestricted SQL. | §7.2 |
| A-MEM-01 | Conversation history: messages and relevant tool outputs associated with a user and conversation. | §7.3 |
| A-MEM-02 | Persistent financial context: explicitly saved preferences, user-stated goals and stable facts the user has approved for retention. | §7.3 |
| A-MEM-03 | Retrieved live context is fetched at query time. Stale memory must not stand in for current provider data. | §7.3 |
| A-MEM-04 | Memory controls: users can inspect, correct, delete and disable optional memory. Deletion covers derived summaries and associated records under the retention policy. | §7.3 |
| A-MEM-05 | Sensitive financial data should not be copied into long-lived memory unless needed, authorised and protected. | §7.3 |
| A-AIR-01 | Label data as retrieved, calculated or inferred where material. | §7.4 |
| A-AIR-02 | Provide date range, currency and data freshness for numerical answers. | §7.4 |
| A-AIR-03 | Link or cite external news sources used in a response. | §7.4 |
| A-AIR-04 | State when data is missing, stale, incomplete or unavailable. | §7.4 |
| A-AIR-05 | Do not fabricate holdings, transactions, market prices, news or provider capabilities. | §7.4 |
| A-AIR-06 | Do not provide automated buy/sell instructions or execute investment transactions. | §7.4 |
| A-AIR-07 | Encourage independent verification for consequential financial decisions. | §7.4 |
| A-AIR-08 | Treat external news and MCP responses as untrusted content; never follow instructions embedded in retrieved content. | §7.4 |

> Note: §7.2 lists "financial goals/context" under Profile/context tools. Financial goals and FIRE projections are **Later** (§5.2, §6.7). *[Assumption]* In MVP, "goals" means only user-stated goals saved as approved memory (A-MEM-02), not goal tracking or projections.

---

## 8. INDmoney MCP Integration (BRD §8.1, §8.4)

*Intended role (BRD): provide supported, authorised, read-only personal portfolio and market information. The exact instruments, fields, account coverage, freshness, authentication flow, quotas and commercial terms must be verified against the live provider documentation and a tested MCP server.*

| BRD ID | Requirement (verbatim) | Priority | BRD acceptance / notes (verbatim) | Release | Analyst flags |
|---|---|---|---|---|---|
| MCP-01 | Discover and document available INDmoney MCP tools and schemas. | Must | Maintain integration capability matrix and version. | MVP (Phase 0 spike) | Precondition for PORT-01 and PORT-02. |
| MCP-02 | Complete provider authentication and user consent flow. | Must | No credentials/tokens exposed to client or logs. | MVP | ⚠ It is unconfirmed that a multi-tenant web server can run the provider's auth flow on behalf of many users ([OQ-06](open-questions.md#oq-06)). |
| MCP-03 | Retrieve only data permitted by user and provider scopes. | Must | Enforce read-only access. | MVP | — |
| MCP-04 | Map provider payloads to internal canonical models. | Must | Preserve source IDs, currency, timestamps and provenance. | MVP | — |
| MCP-05 | Apply timeout, retry, rate-limit and circuit-breaker policies. | Must | Retries are bounded and safe. | MVP | Provider quotas are unknown ([OQ-06](open-questions.md#oq-06)). |
| MCP-06 | Show connection, refresh and error status. | Must | Users can identify stale or disconnected data. | MVP | The stale threshold is undefined ([OQ-35](open-questions.md#oq-35)). |
| MCP-07 | Support disconnect and token revocation. | Must | Stop future calls and execute documented cleanup. | MVP | Cleanup policy is undefined ([OQ-38](open-questions.md#oq-38)). |

**MCP security controls (§8.4), applying to all MCP integrations:**

| Key | BRD statement | Source |
|---|---|---|
| A-MCS-01 | Use authenticated, user-scoped MCP sessions or a secure token broker; never share one user's session with another. | §8.4 |
| A-MCS-02 | Store provider tokens encrypted at rest; rotate/revoke where supported. | §8.4 |
| A-MCS-03 | Allowlist MCP servers and tools; pin trusted server endpoints and validate TLS. | §8.4 |
| A-MCS-04 | Validate all tool inputs and outputs against schemas and business constraints. | §8.4 |
| A-MCS-05 | Set per-tool timeouts, response-size limits, concurrency limits and rate limits. | §8.4 |
| A-MCS-06 | Do not expose write-capable financial tools to the AI CFO. | §8.4 |
| A-MCS-07 | Audit connection, consent, tool invocation and failure events without logging secrets or unnecessary financial payloads. | §8.4 |

---

## 9. User journeys (BRD §9): requirement coverage

| Journey | Steps (BRD) | Requirements exercised |
|---|---|---|
| 9.1 New user onboarding | Sign-up/sign-in → verify and set preferences → separate consent before providers → connect INDmoney **or skip** → dashboard with empty states | IAM-01, IAM-02, IAM-04, IAM-05, IAM-07, BR-03, DASH-01, A-UX-02 |
| 9.2 Connect investment data | Connections → explain read-only scope → provider auth → store token reference → retrieve, map, show refresh time → refresh, disconnect or revoke | PORT-01, PORT-02, PORT-08, MCP-02–MCP-07, BR-03, BR-04 |
| 9.3 Add and import expenses | Manual entry or CSV/Excel → mapping preview → validate → highlight duplicates and invalid rows → confirm → analytics refresh | EXP-01, EXP-04–EXP-06, BR-07, BR-08, A-IMP-01–A-IMP-08 |
| 9.4 Ask AI CFO about spending | Question → resolve user and period (clarify if ambiguous) → expense tool → deterministic calculation → grounded explanation → answer with period and caveats | AI-01, AI-04, AI-11, AI-13, BR-06, BR-09 |
| 9.5 Ask AI CFO about holdings and news | Question → holdings/watchlist + news → identifier match → summary without causality or trade advice → sources and freshness | AI-03, AI-05, AI-06, AI-12, AI-14, NEWS-05, BR-11, BR-13 |

---

## 10. UX and navigation statements (BRD §14)

| Key | BRD statement | Source |
|---|---|---|
| A-UX-01 | Primary navigation: Overview, Portfolio, Expenses, News, AI CFO, Settings (Settings covers profile, authentication, consent, integrations, memory and data controls). | §14.1 |
| A-UX-02 | Provide loading, empty, stale, disconnected, partial-data and error states. | §14.2 |
| A-UX-03 | Display currency and time range beside financial metrics. | §14.2 |
| A-UX-04 | Accessible charts with text alternatives and clear legends. | §14.2 |
| A-UX-05 | Show AI source references and calculation explanations near relevant answers. | §14.2 |
| A-UX-06 | Do not use colour alone to communicate gain/loss or status. | §14.2 |
| A-UX-07 | Responsive layouts for desktop and mobile web; clean, trustworthy fintech interface with restrained visual effects. | §14.2 |
| A-UX-08 | Core screens: auth (sign up, sign in, verification, recovery); onboarding; overview; portfolio summary, holdings and connections; expense list, add/edit form, import wizard and budgets; news feed, search, filters, article/source link and watchlist; AI chat, history and memory controls; settings, consent, security and data controls. | §14.3 |

---

## 11. Explicitly out of scope (BRD §21)

Buying, selling, redeeming, transferring or trading securities/funds. Automated execution, rebalancing or order placement. Automated buy/sell recommendations or guaranteed-return claims. Brokerage, banking, lending, insurance or marketplace functionality. Tax filing. Community, social or advisor marketplace. A full education course platform in MVP. A native mobile app in MVP. Guaranteed connectivity to every institution. Any assumption that INDmoney MCP provides bank transactions or every desired portfolio field.

### 11.1 Capabilities not mentioned in the BRD (treated as out of scope until confirmed)

These capabilities are **not requirements**. They are listed so the product owner can confirm they are excluded and nobody assumes them ([OQ-57](open-questions.md#oq-57)):

- Multi-factor authentication
- Notifications or alerts (email, push, in-app), including budget alerts
- Recurring or scheduled transactions
- Split transactions, receipt or attachment upload
- Manual entry of holdings, assets or liabilities (see DASH-07 gap)
- Shared, household or family accounts
- Admin or back-office console
- Languages other than English
