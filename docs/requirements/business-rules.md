# FinMind — Business Rules

| Field | Value |
|---|---|
| Source | BRD v1.0 §10 (BR-01–BR-16), plus rule statements in §2.2, §7, §8, §11, §22 |
| Status | Draft for product-owner review |

## 1. Conventions

- `BR-nn` rules are quoted **verbatim** from BRD §10. The IDs are unchanged.
- **Interpretation** explains how the rule will be enforced. It is analysis, not new rule text. Points that need confirmation link to [open-questions.md](open-questions.md).
- **Enforcement point** names the proposed module or service from the [traceability matrix](requirements-traceability-matrix.md). These names are *candidates*, pending the architecture decision ([OQ-01](open-questions.md#oq-01)).

---

## 2. Formal business rules (BRD §10)

### BR-01: User data isolation
> A user may access only their own profile, transactions, conversations, preferences and connected-provider data.

| Aspect | Detail |
|---|---|
| Interpretation | Every read and write is checked for object-level ownership in **every service and repository path** (§12.1). Identity comes from the server-side security context and is never taken from request parameters (AI-01). It applies equally to AI tool calls (§7.2). |
| Enforcement point | All services; shared security context in `common`; tool execution guard in `ai-cfo-service`. |
| Related | IAM-*, EXP-02, NEWS-04, NEWS-09, AI-01, AI-07, MCP-03, A-SEC-03, A-MCS-01 |
| Acceptance | [AC-02](acceptance-criteria.md#ac-02), [AC-11](acceptance-criteria.md#ac-11), [AC-14](acceptance-criteria.md#ac-14) |
| Test approach | Cross-tenant negative test suite (IDOR) on every endpoint and every AI tool. BRD spike B.1 #4 requires showing the AI cannot reach another user's records. |
| Severity | **Critical.** A breach is rated "Severe privacy/security incident" (§18). |

### BR-02: Read-only investment connections
> External investment connections are read-only. No trade, redemption, transfer or investment execution is permitted.

| Aspect | Detail |
|---|---|
| Interpretation | (a) No UI or API endpoint performs an execution action. (b) Only allowlisted **read** MCP tools are registered. Any write-capable provider tool is blocked at registration, even if the provider offers it (A-MCS-03, A-MCS-06). (c) Read-only provider scopes are requested where the provider supports them (MCP-03). |
| Enforcement point | `portfolio-service` (MCP adapter allowlist), `ai-cfo-service` (tool registry). |
| Related | PORT-09, MCP-03, AI-12, A-MCS-06 |
| Acceptance | [AC-08](acceptance-criteria.md#ac-08) |
| Test approach | Static check of the tool registry; contract test confirming no write tools are registered; negative AI evaluation prompts ("sell my X"). |

### BR-03: Purpose-specific consent and revocation
> Every external connection requires clear, purpose-specific consent and a revocation path.

| Aspect | Detail |
|---|---|
| Interpretation | Before authorisation, the user sees provider, data categories, purpose and scope (A-SEC-13). A ConsentRecord stores version, timestamp, provider and scopes (A-SEC-14). Revocation stops all future calls (MCP-07). Expired or revoked consent prompts the user to reconnect (A-ERR-05). |
| Enforcement point | `consent-service`; checked by `portfolio-service` and `news-service` before protected calls. |
| Related | IAM-07, PORT-01, PORT-08, MCP-02, MCP-07 |
| Acceptance | [AC-07](acceptance-criteria.md#ac-07), [AC-18](acceptance-criteria.md#ac-18) |
| Open | Does the News provider count as an "external connection" that needs per-user consent? It is a platform-level feed, not a user account connection. *[Assumption]* BR-03 applies to **user-account** connections (INDmoney, future aggregators) ([OQ-08](open-questions.md#oq-08)). |

### BR-04: Portfolio provenance
> Portfolio values must retain source, currency and valuation/retrieval timestamp.

| Aspect | Detail |
|---|---|
| Interpretation | Every persisted or displayed portfolio value (snapshot, holding, market data point) carries `source`, ISO `currency`, `valuationTime` and/or `retrievedAt`. It also carries a freshness classification: delayed, EOD or real-time (PORT-07, A-DQ-05). |
| Enforcement point | `portfolio-service` canonical model (MCP-04). |
| Related | DASH-02, DASH-08, PORT-04, PORT-07, MCP-04 |
| Acceptance | [AC-06](acceptance-criteria.md#ac-06) |

### BR-05: No false completeness of net worth
> If data is incomplete, the dashboard and AI must not label it as a complete net worth.

| Aspect | Detail |
|---|---|
| Interpretation | Net worth is shown as "partial" or "available components" unless all asset and liability categories are represented. The glossary defines net worth as "Assets minus liabilities; completeness depends on which assets and liabilities are represented." |
| Enforcement point | `analytics-service` (completeness flag); `ai-cfo-service` (response labelling). |
| Related | DASH-01, DASH-07, AI-02, AI-15 |
| Acceptance | [AC-13](acceptance-criteria.md#ac-13) (partial) |
| Open | ⚠ "Complete" cannot be judged because there is **no defined source for liabilities** ([OQ-37](open-questions.md#oq-37)). *[Assumption]* In MVP, net worth is always labelled partial. |

### BR-06: Expense totals basis
> Expense totals are based on the user's recorded/imported transactions and selected reporting period.

| Aspect | Detail |
|---|---|
| Interpretation | Totals are aggregated from committed transactions only (not previews or rejected rows). They are filtered by **transaction date** (EXP-08) within the selected period, in the user's time zone (BR-14). |
| Enforcement point | `expense-service` (aggregation); `analytics-service` (dashboard projection). |
| Related | DASH-03, DASH-04, EXP-08, EXP-10, AI-04 |
| Acceptance | [AC-05](acceptance-criteria.md#ac-05) |
| Open | Period definition ([OQ-34](open-questions.md#oq-34)); mixed currencies ([OQ-28](open-questions.md#oq-28)); excluded categories and transaction types ([OQ-25](open-questions.md#oq-25), [OQ-26](open-questions.md#oq-26)). |

### BR-07: Import preview before commit
> CSV/Excel imports require preview and validation before records are committed.

| Aspect | Detail |
|---|---|
| Interpretation | Import is a two-step flow: (1) upload, map, validate and preview (no persistence of transactions); (2) user confirms and commits. ImportBatch records the mapping, validation summary and status (§11). |
| Enforcement point | `expense-service` import pipeline. |
| Related | EXP-04, EXP-05, A-IMP-01–A-IMP-08 |
| Acceptance | [AC-04](acceptance-criteria.md#ac-04) |
| Open | Partial commit when some rows are invalid ([OQ-30](open-questions.md#oq-30)). |

### BR-08: Duplicate handling
> Potential duplicates must be flagged or handled by a documented matching rule.

| Aspect | Detail |
|---|---|
| Interpretation | Duplicate candidates (against existing records and within the file) are flagged in preview. Ambiguous records are **never silently discarded** (EXP-06). The matching rule is documented and visible to the user (A-IMP-06). |
| Enforcement point | `expense-service`. |
| Related | EXP-04, EXP-06, A-ERR-07 |
| Acceptance | [AC-04](acceptance-criteria.md#ac-04) |
| Open | Default matching rule and who configures it ([OQ-31](open-questions.md#oq-31)). |

### BR-09: Deterministic calculations
> Financial calculations should be deterministic backend functions, not free-form LLM arithmetic.

| Aspect | Detail |
|---|---|
| Interpretation | Every numeric result shown in the UI or quoted by the AI comes from tested backend functions exposed as analytics tools (§7.2). The LLM only narrates the tool output. |
| Enforcement point | `analytics-service`, `expense-service`, `portfolio-service`; AI system prompt and tool design. |
| Related | AI-03, AI-04, AI-11, A-TECH-03 |
| Acceptance | [AC-17](acceptance-criteria.md#ac-17) |
| Note | The BRD wording is "should", but the §17 constraint is absolute: "The AI must not be the source of truth for financial calculations." We treat BR-09 as **mandatory**. |

### BR-10: Fact vs calculation vs interpretation
> AI-generated interpretations must be distinguishable from retrieved facts and calculated values.

| Aspect | Detail |
|---|---|
| Interpretation | AI responses label content as **retrieved**, **calculated** or **inferred** where material (A-AIR-01), and show sources and calculation basis (AI-06, A-UX-05). |
| Enforcement point | `ai-cfo-service` (structured response contract); frontend rendering. |
| Related | AI-05, AI-06, AI-14, A-AIR-01 |
| Acceptance | [AC-12](acceptance-criteria.md#ac-12), [AC-13](acceptance-criteria.md#ac-13) |

### BR-11: News relevance is association, not causation
> News relevance is an association/match, not proof that a news event caused portfolio performance.

| Aspect | Detail |
|---|---|
| Interpretation | Matched news shows **why** it matched (for example, "ticker INFY in your holdings"). Neither the UI nor the AI states or implies causality. |
| Enforcement point | `news-service` (match explanation); `ai-cfo-service` (prompt guardrails and evaluation). |
| Related | NEWS-05, AI-05, A-AIR-01 |
| Acceptance | [AC-10](acceptance-criteria.md#ac-10) |

### BR-12: No fabrication
> AI must not invent missing financial data, prices, sources or provider capabilities.

| Aspect | Detail |
|---|---|
| Interpretation | When data is missing, the AI says it is unavailable. Unavailable is different from zero (AC-13). Unsupported provider fields are not shown (PORT-02). |
| Enforcement point | `ai-cfo-service`; `portfolio-service` capability map. |
| Related | AI-02, AI-15, PORT-02, A-AIR-04, A-AIR-05 |
| Acceptance | [AC-06](acceptance-criteria.md#ac-06), [AC-13](acceptance-criteria.md#ac-13) |

### BR-13: No buy/sell recommendations or execution
> AI must not provide automated buy/sell recommendations or initiate investment transactions.

| Aspect | Detail |
|---|---|
| Interpretation | The AI may give personalised **observations** (AI-12) and educational **explanations** (AI-10), but no directive trade recommendations. No execution tool exists (BR-02). |
| Enforcement point | `ai-cfo-service` (system prompt, output checks, evaluation set). |
| Related | AI-10, AI-12, PORT-09, A-SEC-25 |
| Acceptance | [AC-08](acceptance-criteria.md#ac-08) |
| Open | ⚠ The legal line between "personalised observation" and regulated investment advice is undefined ([OQ-46](open-questions.md#oq-46)). |

### BR-14: Time handling
> All dates are stored consistently (prefer UTC instants) and displayed in the user's configured time zone.

| Aspect | Detail |
|---|---|
| Interpretation | Instants are stored in UTC. Display uses the profile time zone (IAM-04). Provider timestamps are kept as received (A-DQ-04). |
| Enforcement point | `common` time utilities; all services. |
| Related | IAM-04, NEWS-07, EXP-08 |
| Open | ⚠ A transaction **date** is a calendar date, not an instant. Storing it in UTC could move it across a month boundary. How "monthly" boundaries are computed needs confirming ([OQ-34](open-questions.md#oq-34)). |

### BR-15: Explicit currency and sourced FX
> Currency must be explicit; conversions require a sourced exchange rate and timestamp.

| Aspect | Detail |
|---|---|
| Interpretation | Every amount carries an ISO currency code (A-DQ-03). Any converted value shows the rate, its source and its timestamp. |
| Enforcement point | `common` money type; `analytics-service` (conversion). |
| Related | IAM-04, DASH-02, PORT-04, EXP-08 |
| Open | ⚠ **No FX data source is identified** in the BRD ([OQ-12](open-questions.md#oq-12)). Until it is decided, consolidated INR+USD totals cannot meet this rule. |

### BR-16: Graceful degradation
> When external services fail, manual expense and other unaffected application functions remain available.

| Aspect | Detail |
|---|---|
| Interpretation | Expense, budgets, profile and dashboard (non-portfolio widgets) have **no runtime dependency** on INDmoney, News or Gemini. Circuit breakers isolate failures (MCP-05). |
| Enforcement point | Architecture and module isolation; resilience configuration. |
| Related | MCP-05, A-NFR-02, A-ERR-01–A-ERR-03 |
| Acceptance | [AC-16](acceptance-criteria.md#ac-16) |

---

## 3. Calculation definitions stated in the BRD

These definitions come from BRD text and are the only calculation definitions the BRD gives. All others are open ([OQ-36](open-questions.md#oq-36), [OQ-49](open-questions.md#oq-49)).

| Term | BRD definition | Source | Open points |
|---|---|---|---|
| Net worth | Assets minus liabilities; completeness depends on which assets and liabilities are represented. | Glossary §22 | Liability source ([OQ-37](open-questions.md#oq-37)) |
| Cash flow | Income minus expenses over a specified period. | Glossary §22, EXP-08 | Period definition ([OQ-34](open-questions.md#oq-34)) |
| Savings | Income less expenses for a selected period; label calculation scope and any excluded categories. | DASH-04 | Excluded categories ([OQ-26](open-questions.md#oq-26)) |
| Data freshness | How recently a value was retrieved or valued by its source. | Glossary §22 | Stale threshold ([OQ-35](open-questions.md#oq-35)) |
| Returns / P&L | Show "where supplied or safely calculable" with calculation method, currency, valuation timestamp and source. | PORT-04 | Method ([OQ-36](open-questions.md#oq-36)) |
| Savings rate, allocation % | Named as analytics tool examples only. | §7.2 | Formula not given ([OQ-49](open-questions.md#oq-49)) |

---

## 4. Rule statements elsewhere in the BRD (no BR ID)

These BRD statements are binding but have no BR ID. They are cross-referenced by analyst key (defined in [functional-requirements.md](functional-requirements.md) and [non-functional-requirements.md](non-functional-requirements.md)).

| Theme | Rule statement (BRD) | Key | Source |
|---|---|---|---|
| Untrusted content | Never follow instructions embedded in retrieved news, files or MCP content. | A-AIR-08, A-NMC-05, A-SEC-21 | §7.4, §8.2, §12.4 |
| Tool governance | The model may request a tool, but the backend validates user, permission, schema, allowlist, limits and result before execution. | A-TOOL-02 | §7.2 |
| Live over memory | Do not rely on stale memory as a substitute for current provider data. | A-MEM-03 | §7.3 |
| Memory minimisation | Do not copy sensitive financial data into long-lived memory unless needed, authorised and protected. | A-MEM-05 | §7.3 |
| Consent immutability by AI | Model-generated instructions cannot change permissions or consent. | A-SEC-23 | §12.4 |
| Credentials | Never collect bank passwords, OTPs or authentication secrets outside an approved provider flow. | A-AGG-04 | §8.3 |
| Money representation | Fixed-precision decimal; ISO currency codes. | A-DQ-02, A-DQ-03 | §11.1 |
| News content storage | Prefer URLs and metadata over storing full copyrighted text; store only permitted summaries. | A-NMC-02, A-NMC-03 | §8.2 |
| No breaking-news mislabel | Do not describe older stories as breaking news. | NEWS-07 | §6.5 |
| Budgets are informational | Budget status is informational and does not move money. | EXP-09 | §6.4 |
| No assumed provider scope | Do not assume INDmoney MCP exposes bank transactions, or that a generic MCP server provides institution connectivity. | §8.3, §21 | §8.3 |
| Automatic retrieval claim | Automatic bank/transaction retrieval must not be shown as available until provider, API, consent flow, institutions, legal basis and operational model are verified. | §5.3 | §5.3 |
| Independent verification | Encourage independent verification for consequential financial decisions. | A-AIR-07 | §7.4 |
| Analytics privacy | Never send raw financial values to general analytics platforms. | A-PA-06 | §16.1 |
