# FinMind — Open Questions, Risks, Assumptions and BRD Inconsistencies

| Field | Value |
|---|---|
| Source | BRD v1.0 (all sections, especially §17, §18, Appendix B), analyst review, and [Decision Register](../decisions/decision-register.md) |
| Status | **M2 (10 Dec 2026) & M3 (11 Dec 2026) Security Gates Approved — 8 Resolved, 3 Partially Resolved, 13 Blocked, 33 Pending** |

## 1. How to read this document

- **Origin:** `BRD-B` = listed in BRD Appendix B (*Open Decisions and Validation Checklist*). `Analyst` = found during this analysis (missing, ambiguous or conflicting information).
- **Status:**
  - `Resolved` — Decided in [decision-register.md](../decisions/decision-register.md) (proposed baseline active for M0; final architecture sign-off occurs after M0 review).
  - `Partially Resolved` — One part is decided in [decision-register.md](../decisions/decision-register.md); remaining sub-questions are `Pending`.
  - `Blocked` — Cannot be decided until an M0 technical spike ([m0-validation-plan.md](../validation/m0-validation-plan.md)) or an upstream decision completes.
  - `Pending` — Awaiting Product Owner, Engineering, Security, or Legal decision (not blocked by an M0 spike).
- **Blocks:** the earliest roadmap module ([development-roadmap.md](development-roadmap.md)) that cannot be finished until the question is answered.
- **Owner (proposed):** PO = Product owner · ENG = Engineering owner · SEC = Security/privacy reviewer · LEGAL = Legal/compliance. *The BRD lists all three sign-off roles as "To be assigned" ([OQ-50](#oq-50)).*
- **Severity:** 🔴 High (blocks a Must requirement or launch) · 🟠 Medium (blocks design detail) · 🟢 Low (can default safely and confirm later).

### 1.1 Open-question status summary

| Status | Count | IDs |
|---|---:|---|
| **Resolved** | 8 | `OQ-01`, `OQ-03`, `OQ-14`, `OQ-17`, `OQ-18`, `OQ-19`, `OQ-23`, `OQ-25` |
| **Partially Resolved** *(remainder Pending)* | 3 | `OQ-04`, `OQ-12`, `OQ-54` |
| **Blocked** *(M0 Spikes / upstream dependency)* | 13 | `OQ-02`, `OQ-06`, `OQ-07`, `OQ-08`, `OQ-09`, `OQ-10`, `OQ-11`, `OQ-13`, `OQ-28`, `OQ-35`, `OQ-36`, `OQ-37`, `OQ-40` |
| **Pending** *(PO / ENG / SEC / LEGAL)* | 33 | `OQ-05`, `OQ-15`, `OQ-16`, `OQ-20`–`OQ-22`, `OQ-24`, `OQ-26`, `OQ-27`, `OQ-29`–`OQ-34`, `OQ-38`, `OQ-39`, `OQ-41`–`OQ-53`, `OQ-55`–`OQ-57` |
| **Total** | **57** | — |

---

## 2. Open questions and unresolved decisions

### 2.1 Architecture and platform

| ID | Question / decision needed | Origin | Related | Blocks | Owner | Sev. | Status | Decision / Blocker |
|---|---|---|---|---|---|---|---|---|
| <a id="oq-01"></a>OQ-01 | **Microservices vs modular monolith.** The Phase 0 brief asks for a "Proposed Microservice" per requirement. BRD Appendix A.1 says: *"Start with a modular monolith … Do not introduce microservices until scale, team ownership or independent deployment needs justify them."* §7.1 also places AI orchestration and calculations "inside the Spring Boot application". **Decision:** (a) modular monolith whose modules are drawn as service boundaries, or (b) physical microservices from day one (needs a documented BRD deviation). | Analyst | A-TECH-08, A-ORC-03 | M1 | PO + ENG | 🔴 | **Resolved** | [DEC-01](../decisions/decision-register.md#dec-01): **Approved PO Decision — physical microservices from day one** (explicitly supersedes BRD Appendix A.1; cross-service REST & DB-per-service pattern verified in [Spike 4](../validation/user-scoped-tools-spike.md)). |
| <a id="oq-02"></a>OQ-02 | Pin compatible Java 21 / Spring Boot / Spring AI versions. Confirm which Spring AI module supports the **Gemini Developer API with an API key** (rather than Vertex AI with service-account auth). Confirm the Spring AI MCP client supports the transport and auth INDmoney requires. | BRD-B | A-TECH-01, A-ORC-02 | M0 | ENG | 🔴 | **Blocked** | **Phase 1 POM audit ([ADR-006](../architecture/architecture-decisions.md#adr-006)):** Verified Maven Central exact `4.2.0` alignment for Spring Boot `4.2.0`, Spring AI `2.1.0`, Spring Cloud `2026.0.0`, Springdoc `3.2.1`, AMQP, Redis, Flyway & OTel. **Still open/blocked:** live Gemini (`GEMINI_API_KEY`), live INDmoney OAuth, `resilience4j-spring-boot4:2.4.0` vs Boot `4.2.0` runtime check, Gateway WebFlux vs WebMVC flavor, and Docker container runtime checks. |
| <a id="oq-03"></a>OQ-03 | Authentication token strategy: server-side session (cookie) or access/refresh tokens. Covers refresh, revocation (IAM-03), inter-service user-identity propagation under microservices (`DEC-01`), and the later mobile client (A-TECH-09). | BRD-B | IAM-03, A-SEC-05 | M1 | ENG + SEC | 🔴 | **Resolved** | **Approved 10 Dec 2026 ([ADR-007](../architecture/architecture-decisions.md#adr-007)):** `RS256` (RSA-2048 + `kid` JWKS) 15-min access JWT (`iss=https://api.finmind.app`, `aud=finmind-api`) in React memory; rotating 256-bit SHA-256-hashed 14-day refresh token with family replay revocation via `HttpOnly; SameSite=Strict; Path=/api/v1/auth` cookie (`Secure=true` in prod) + Origin/Referer & `X-Requested-With` CSRF checks; Redis `id:rev:<jti>` immediate revocation. |
| <a id="oq-04"></a>OQ-04 | AWS region, dev/staging/prod environments, budget, secrets manager and pipeline. Includes **data residency** for user financial data and for prompts sent to Gemini. | BRD-B | A-TECH-06, A-SEC-26 | M1 (envs), M10 (prod) | ENG + LEGAL | 🟠 | **Partially Resolved** | [DEC-04](../decisions/decision-register.md#dec-04) resolves local Docker-first dev. AWS region, staging/prod envs, budget & data residency remain **Pending**. |
| <a id="oq-05"></a>OQ-05 | NFR targets: expected concurrent users, availability SLO, p95 API latency, AI response budget, provider latency budget, RPO/RTO. | BRD-B | A-NFR-01/02/03/12 | M10 | PO + ENG | 🟠 | **Pending** | Baseline AI latency will be measured in M0 Spike 1; formal SLOs pending PO + ENG. |

### 2.2 External integrations

| ID | Question / decision needed | Origin | Related | Blocks | Owner | Sev. | Status | Decision / Blocker |
|---|---|---|---|---|---|---|---|---|
| <a id="oq-06"></a>OQ-06 | **INDmoney MCP compatibility:** transport, authentication, supported hosts/clients, tools, scopes, quotas, commercial terms. **Also: can a multi-tenant server-side web application act as the MCP client for many users?** Preliminary, *unverified* desk research suggests the server targets personal AI desktop clients and uses consumer sign-in (mobile/OTP/MPIN) with a read-only consent screen. Whether third-party platforms may use it on behalf of their users must be confirmed with INDmoney. | BRD-B + Analyst | PORT-01, MCP-01–MCP-07 | M0 → M6 | ENG + LEGAL | 🔴 | **Blocked** | **Wave 1 progress:** Live public OAuth 2.1 metadata verified on `https://mcp.indmoney.com/` (PKCE `S256`, `refresh_token`, `/register`, `/revoke`, scopes `portfolio:read`, `market:read`, **`insights:write`** — must strip write scope). **Blocked** on commercial multi-tenant ToS review (`www.indmoney.com/mcp` Cloudflare-gated), `/register` redirect-URI policy, and authorized live test ([Spike 2](../validation/indmoney-mcp-spike.md), [DEC-14](../decisions/decision-register.md#dec-14)). |
| <a id="oq-07"></a>OQ-07 | INDmoney **capability map:** which instruments (Indian/US stocks, MFs, SIPs, others?), which fields (cost basis, returns, sector), freshness, and how much **history** (affects DASH-05 trends and PortfolioSnapshot retention). Are liabilities exposed? | BRD-B | PORT-02–PORT-07, DASH-05, DASH-07 | M6 | ENG | 🔴 | **Blocked** | Blocked on **M0 Spike 2** tool discovery (`MCP-01`). |
| <a id="oq-08"></a>OQ-08 | **News provider selection** and India/US coverage, search, timestamps, links, rate limits, licensing. Must it be an MCP server (§8.2 title), or is a REST API acceptable (§1.1 permits "other documented APIs/connectors")? Is a news feed an "external connection" that needs user consent under BR-03? | BRD-B + Analyst | NEWS-01–NEWS-09, BR-03 | M0 → M8 | PO + ENG + LEGAL | 🔴 | **Blocked** | **Wave 1 progress:** Weighted evaluation shortlisted **Marketaux (REST)** (primary candidate, `4.15/5`) and **GNews (REST)** (low-cost commercial fallback); live EODHD demo flagged missing `publisher` & full copyrighted body text ([Spike 3](../validation/news-provider-evaluation.md)). **Blocked** on free-tier API key for live India+US verification & commercial display ToS review ([DEC-15](../decisions/decision-register.md#dec-15)). `BR-03` consent sub-question Pending PO. |
| <a id="oq-09"></a>OQ-09 | Where does the news **summary** in NEWS-02 come from: provider-supplied or AI-generated? May it be stored or redistributed? | Analyst | NEWS-02, A-NMC-02/03 | M8 | PO + LEGAL | 🟠 | **Blocked** | Blocked on **M0 Spike 3** provider licensing review. |
| <a id="oq-10"></a>OQ-10 | **Market data source** for PORT-07 and for watchlist instruments the user does not hold. INDmoney only? A separate market-data provider? How is delayed / EOD / real-time classified? | Analyst | PORT-07, NEWS-04 | M6 | PO + ENG | 🟠 | **Blocked** | Blocked on **M0 Spike 2** capability discovery. |
| <a id="oq-11"></a>OQ-11 | **Instrument reference data:** how tickers, ISINs, provider IDs and company names are normalised across INDmoney and the news provider (NEWS-05, A-NMC-04). Where does sector classification come from (PORT-05)? | Analyst | NEWS-05, PORT-05, Instrument entity | M6, M8 | ENG | 🟠 | **Blocked** | Blocked on **M0 Spikes 2 & 3** (depends on identifiers returned by both providers). |
| <a id="oq-12"></a>OQ-12 | **Currency handling:** default reporting currency. **FX rate source** and timestamp rules for mixed INR/USD (BR-15). Supported currencies list. | BRD-B + Analyst | BR-15, IAM-04, DASH-02, PORT-04 | M3 (money model), M7 | PO + ENG | 🔴 | **Partially Resolved** | [DEC-12](../decisions/decision-register.md#dec-12) sets `INR` as default reporting currency with explicit sourced FX conversions. **FX rate provider/source & supported currencies remain Pending.** |
| <a id="oq-13"></a>OQ-13 | Exact Gemini model, region, quota, rate limits, cost budget and fallback behaviour. | BRD-B | A-ORC-01/04 | M0 → M9 | ENG + PO | 🟠 | **Blocked** | **Wave 1 progress:** Confirmed Paid Tier required for non-training data privacy on real user data; `GoogleGenAiChatModel` supports configurable model ID string ([Spike 1](../validation/gemini-spring-ai-spike.md)). **Blocked** on `GEMINI_API_KEY` for live latency/token/structured-output benchmark. |
| <a id="oq-14"></a>OQ-14 | **Gemini API key ownership.** §7.1 says *"The user's Gemini API key"* and §17 says *"The user has access to a Gemini API key and will configure it securely for the backend."* Does "user" mean the project owner (one platform-wide key) or each end user (bring-your-own-key)? | Analyst | A-ORC-01, AC-15 | M9 | PO | 🔴 | **Resolved** | [DEC-11](../decisions/decision-register.md#dec-11): Platform-managed server-side API key. |
| <a id="oq-15"></a>OQ-15 | Email delivery provider for verification and recovery emails (IAM-01, IAM-05). The BRD names none. | Analyst | IAM-01, IAM-05 | M1 | ENG | 🟠 | **Pending** | Needed for M1 (`identity-service`); local dev can use Mailpit/MailHog in Docker. |
| <a id="oq-16"></a>OQ-16 | Automatic transaction retrieval provider (compliant aggregator, institutions, consent, revocation, legal basis). **Please confirm this is out of MVP** (EXP-11 = Later). | BRD-B | EXP-11, A-AGG-* | M11 | PO + LEGAL | 🟢 | **Pending** | Post-MVP (`M11`). |

### 2.3 Identity, privacy and governance

| ID | Question / decision needed | Origin | Related | Blocks | Owner | Sev. | Status | Decision / Blocker |
|---|---|---|---|---|---|---|---|---|
| <a id="oq-17"></a>OQ-17 | Password policy (length, complexity, breached-password check), lockout thresholds, recovery-token lifetime. **Is MFA in scope?** The BRD does not mention it. | Analyst | IAM-01, IAM-05, A-SEC-05 | M1 | SEC | 🟠 | **Resolved** | **Approved 10 Dec 2026 (M2 Gate 2):** Argon2id (`19 MiB`, `2` iterations, `p=1`); 12–128 chars with upper/lower/digit/special; 5 consecutive failures → 15-min lockout; Redis IP auth rate limit `10 req/min`; 24h email verification token; 1h password-reset token; resend cooldown 60s (max 3 per 15 min); MFA out of MVP scope. |
| <a id="oq-18"></a>OQ-18 | Identity linking: what happens when a Google sign-in uses the same email as an existing password account? | Analyst | IAM-02 | M1 | SEC + PO | 🟠 | **Resolved** | **Approved 10 Dec 2026 (M2 Gate 4):** Silent account linking prohibited (`409 IDENTITY_LINK_VERIFICATION_REQUIRED`); explicit authenticated linking required when enabled. Google OIDC remains disabled by default throughout M2 (no Google credentials required). |
| <a id="oq-19"></a>OQ-19 | Which integrations count as "sensitive" and need a verified email (IAM-01)? *[Suggestion]* All provider connections. | Analyst | IAM-01, PORT-01 | M1 | PO | 🟢 | **Resolved** | **Approved 10 Dec 2026 (M2 Gate 3):** Verified email required before issuing login credentials (`403 EMAIL_NOT_VERIFIED` returned only after valid password check; invalid credentials never reveal account existence) AND required for all future external financial provider integrations. |
| <a id="oq-20"></a>OQ-20 | Data export: scope (profile, transactions, conversations, memory, consents?), format (CSV/JSON), sync vs async, turnaround. IAM-06 (account export, Must) overlaps EXP-12 (transaction export, Should). See I-12. | Analyst | IAM-06, EXP-12 | M10 | PO + LEGAL | 🟠 | **Pending** | M3 Gate 4 (11 Dec 2026) authorizes gated request registration & status tracking ONLY; actual multi-DB export execution, format & scope remain **Pending** PO + LEGAL approval. |
| <a id="oq-21"></a>OQ-21 | Account deletion: hard vs soft delete, grace period, provider-token revocation, backup purge, legally required retention. | Analyst | IAM-06, A-SEC-17 | M10 | LEGAL + SEC | 🔴 | **Pending** | M3 Gate 4 (11 Dec 2026) authorizes gated request registration & status tracking ONLY (no irreversible deletion executed); grace period, purge & retention remain **Pending** LEGAL + SEC approval. |
| <a id="oq-22"></a>OQ-22 | Retention periods for transactions, deleted transactions, provider payloads, portfolio snapshots, conversations, tool outputs, memory, audit events and backups. | BRD-B | EXP-02, A-DQ-07, AI-07 | M3 (design), M10 | LEGAL + SEC | 🔴 | **Pending** | Retention schedule remains **Pending** LEGAL + SEC input; M3 keeps audit/consent retention configurable. |
| <a id="oq-23"></a>OQ-23 | Platform-level Terms of Service / Privacy Policy acceptance at sign-up, and its versioning. The BRD only specifies provider consent. | Analyst | IAM-07, A-SEC-14 | M1 | LEGAL | 🟠 | **Resolved** | **Approved 10 Dec 2026 (M2 Gate 5):** Registration requires explicit ToS & Privacy acceptance validated against configurable `finmind.auth.current-tos-version` (default `v1.0`), persisting `tos_version` + `tos_accepted_at` (UTC) and linking to draft/versioned platform documents without inventing finalized legal prose. |
| <a id="oq-24"></a>OQ-24 | Are there **admin, support or operator roles**? §12.1 says "role-based access where appropriate" but defines no admin persona or back-office functions. How does support use correlation IDs without seeing financial data? | Analyst | A-SEC-01, A-ERR-11 | M1 | PO | 🟠 | **Pending** | Awaiting PO input prior to M1. |
| <a id="oq-50"></a>OQ-50 | **BRD sign-off:** product, engineering and security owners are "To be assigned" and approval is "Pending". Who approves requirement changes and the answers in this document? | Analyst | Doc control | All | PO | 🔴 | **Pending** | Phase 0 analysis accepted to proceed to M0; named sign-off owners still need assignment before Final Architecture Approval. |
| <a id="oq-52"></a>OQ-52 | Product analytics tooling and its privacy configuration (A-PA-06). | Analyst | A-PA-01–A-PA-06 | M10 | PO + SEC | 🟢 | **Pending** | Awaiting PO + SEC input. |
| <a id="oq-53"></a>OQ-53 | Owner and timing of the compliance review (A-SEC-26), the security-testing standard (e.g. OWASP ASVS level) and the penetration test. | Analyst | A-SEC-26, A-NFR-05 | M10 (launch gate) | PO + LEGAL + SEC | 🔴 | **Pending** | Required before production launch (`M10`). |
| <a id="oq-54"></a>OQ-54 | Can users see their own audit events (e.g. a consent and connection history)? How long are audit events kept? | Analyst | AuditEvent, A-MCS-07 | M3 / M10 | PO + SEC | 🟢 | **Partially Resolved** | **M3 Gate 3 (11 Dec 2026):** Users see user-scoped consent history (`GET /api/v1/consents/history`); raw `audit_events` remains internal/compliance-only with DB-level `REVOKE UPDATE, DELETE` (`DMD-006`). Statutory retention duration remains **Pending** (`OQ-22`). |
| <a id="oq-55"></a>OQ-55 | Browser and version support matrix. Which "core journeys" must meet WCAG 2.2 AA, and what does "where feasible" allow? | Analyst | A-NFR-07, A-NFR-08 | M10 | PO | 🟢 | **Pending** | Awaiting PO input. |

### 2.4 Expenses and income

| ID | Question / decision needed | Origin | Related | Blocks | Owner | Sev. | Status | Decision / Blocker |
|---|---|---|---|---|---|---|---|---|
| <a id="oq-25"></a>OQ-25 | **Transaction types:** only `income` and `expense`? What about transfers between own accounts, refunds, reversals, and **investment contributions such as SIPs**? Are SIPs expenses, excluded, or a separate type? This directly changes savings and cash flow figures. | Analyst | EXP-01, DASH-03, DASH-04 | M3 | PO | 🔴 | **Resolved** | [DEC-13](../decisions/decision-register.md#dec-13): Five separate types defined (`income`, `expense`, `transfer`, `refund`, `investment_contribution`). Formula exclusions tracked in `OQ-26`. |
| <a id="oq-26"></a>OQ-26 | Which categories or transaction types (e.g., `transfer`, `investment_contribution`, `refund`) are **excluded from or netted in savings** (`DASH-04`) and cash flow (`EXP-08`)? | Analyst | DASH-04, EXP-08 | M3, M7 | PO | 🟠 | **Pending** | Follow-up to `DEC-13`; [Spike 4](../validation/user-scoped-tools-spike.md) demonstrated `netExpense = expense - refund` with `transfer` & `investment_contribution` tracked separately. Needs formal PO sign-off before M3/M7. |
| <a id="oq-27"></a>OQ-27 | Default **income** categories (only expense defaults are listed). Can users rename or delete system categories? What happens to transactions when a category is deleted? | Analyst | EXP-03 | M3 | PO | 🟠 | **Pending** | Awaiting PO input prior to M3. |
| <a id="oq-28"></a>OQ-28 | Multi-currency transactions: may a user record USD expenses? How are monthly totals computed across currencies (depends on OQ-12)? Is currency required on entry (EXP-01 omits it; §9.3 validates it)? | Analyst | EXP-01, EXP-08, BR-15 | M3 | PO | 🔴 | **Blocked** | Blocked on FX rate provider selection in `OQ-12` (`DEC-12` establishes `INR` default + sourced FX rule). |
| <a id="oq-29"></a>OQ-29 | CSV specifics: max file size and rows, encodings, delimiters, date formats (DD/MM vs MM/DD), amount sign conventions, separate debit/credit columns, Indian number grouping, supported bank templates. | Analyst | EXP-04, A-IMP-01–A-IMP-03 | M4 | PO + ENG | 🟠 | **Pending** | Awaiting PO + ENG input prior to M4. |
| <a id="oq-30"></a>OQ-30 | **Partial-commit policy.** §9.3 says "accepted rows are saved and rejected rows are downloadable" (partial commit allowed). §15 says "do not partially commit silently". *[Suggested reading]* Partial commit is allowed only after the user explicitly confirms the preview summary. Please confirm. | Analyst | EXP-04, A-ERR-06 | M4 | PO | 🟠 | **Pending** | Awaiting PO confirmation prior to M4. |
| <a id="oq-31"></a>OQ-31 | Default **duplicate-matching rule** (e.g. same date + amount + normalised description?). Tolerance windows. Who configures it ("configurable"): the user, an admin or the system? How is a duplicate resolved: skip, keep both, or merge? | Analyst | EXP-06, BR-08 | M4 | PO | 🟠 | **Pending** | Awaiting PO input prior to M4. |
| <a id="oq-32"></a>OQ-32 | Excel scope (the BRD itself says it "must be specified"): `.xlsx` only or `.xls` too, sheet selection, size limits, formula handling. | BRD (EXP-05) | EXP-05 | M4 (progressive) | PO + ENG | 🟢 | **Pending** | Awaiting PO + ENG input prior to progressive Excel import. |
| <a id="oq-33"></a>OQ-33 | Budgets: monthly only? Rollover? Is any **alert or notification** expected when a budget is exceeded? (The BRD defines no notification capability.) | Analyst | EXP-09 | M5 | PO | 🟢 | **Pending** | Awaiting PO input prior to M5. Note: [ADR-002](../architecture/architecture-decisions.md#adr-002) places Budgets in `expense-service` and defers `notification-service` to `M11` (post-MVP) assuming no MVP budget alerts. |
| <a id="oq-34"></a>OQ-34 | **Reporting period:** calendar month, custom range, or Indian financial year (Apr–Mar)? Month boundaries in the user's time zone. How is "incomplete period" (EXP-10) detected? Should a transaction *date* be stored as a local date rather than a UTC instant (see I-09)? | Analyst | EXP-08, EXP-10, DASH-03, BR-14 | M3 | PO + ENG | 🔴 | **Pending** | [ADR-012](../architecture/architecture-decisions.md#adr-012) proposes ISO `LocalDate` for transaction calendar dates and UTC `Instant` for system timestamps; calendar-month vs financial-year & incomplete-period rules **Pending PO + ENG** prior to Phase 2/M3. |

### 2.5 Portfolio and dashboard

| ID | Question / decision needed | Origin | Related | Blocks | Owner | Sev. | Status | Decision / Blocker |
|---|---|---|---|---|---|---|---|---|
| <a id="oq-35"></a>OQ-35 | Refresh model: on demand, scheduled background sync, or on login? Frequency? After how long is data labelled **stale**? | Analyst | MCP-06, DASH-08, PORT-07 | M6 | PO + ENG | 🟠 | **Blocked** | Blocked on **M0 Spike 2** (depends on INDmoney rate limits & freshness metadata). |
| <a id="oq-36"></a>OQ-36 | **Performance and return methods:** absolute P&L, % return, XIRR, CAGR? XIRR needs cash-flow history that the provider may not supply. Use provider-supplied returns or recalculate them? | Analyst | DASH-02, PORT-04, AI-11 | M6 | PO | 🟠 | **Blocked** | Blocked on **M0 Spike 2** (depends on fields & history returned by provider). |
| <a id="oq-37"></a>OQ-37 | **Assets and liabilities beyond the provider:** DASH-07 needs liabilities, but no requirement defines how they are captured (manual entry? provider?). Is **manual holdings or asset entry** in scope for users without INDmoney? | Analyst | DASH-07, BR-05 | M7 | PO | 🟠 | **Blocked** | Blocked on **M0 Spike 2** (confirm whether INDmoney exposes liabilities) + Pending PO decision on manual entry. |
| <a id="oq-38"></a>OQ-38 | Disconnect policy: on PORT-08 / MCP-07, which cached snapshots and holdings are deleted, kept, or kept until the user asks? | Analyst | PORT-08, MCP-07, A-SEC-16 | M6 | PO + LEGAL | 🟠 | **Pending** | Awaiting PO + LEGAL input prior to M6. |

### 2.6 News

| ID | Question / decision needed | Origin | Related | Blocks | Owner | Sev. | Status | Decision / Blocker |
|---|---|---|---|---|---|---|---|---|
| <a id="oq-39"></a>OQ-39 | **Priority mismatch:** NEWS-05 (highlight news relevant to holdings/watchlist) is **Must**, but NEWS-04 (watchlist) is **Should**. Portfolio access depends on an unvalidated provider. If both are missing, NEWS-05 has nothing to match. Raise NEWS-04 to Must, or accept that NEWS-05 is conditional? | Analyst | NEWS-04, NEWS-05 | M8 | PO | 🟠 | **Pending** | Awaiting PO decision (strongly informed by M0 Spike 2 outcome). |
| <a id="oq-40"></a>OQ-40 | Relevance matching: exact identifier match only, or fuzzy/NLP entity matching? Minimum confidence to show a match? ("where reliable entity matching is possible", §6.5) | Analyst | NEWS-05, BR-11 | M8 | PO + ENG | 🟠 | **Blocked** | Blocked on **M0 Spike 3** (depends on entity/ticker tags returned by candidate news provider). |
| <a id="oq-41"></a>OQ-41 | How old can a story be and still be labelled "breaking" or "latest" (NEWS-07)? | Analyst | NEWS-07 | M8 | PO | 🟢 | **Pending** | Awaiting PO input prior to M8. |

### 2.7 AI CFO

| ID | Question / decision needed | Origin | Related | Blocks | Owner | Sev. | Status | Decision / Blocker |
|---|---|---|---|---|---|---|---|---|
| <a id="oq-42"></a>OQ-42 | **Memory approval mechanism:** does the AI *propose* a memory item that the user confirms, does the user add items manually in Settings, or both? What makes an item "approved"? | Analyst | AI-07, A-MEM-02 | M9 | PO | 🔴 | **Pending** | Awaiting PO input prior to M9. |
| <a id="oq-43"></a>OQ-43 | Can **conversation history** itself be switched off, or only "optional memory" (A-MEM-04)? How long are conversations kept? Are raw **tool outputs** stored with messages (A-MEM-01) despite the minimisation rule (A-MEM-05)? See I-11. | Analyst | AI-07, A-MEM-01/04/05 | M9 | PO + SEC | 🟠 | **Pending** | Awaiting PO + SEC input prior to M9. |
| <a id="oq-44"></a>OQ-44 | **AI quality thresholds** that gate Phase 4: grounding, calculation-correctness, citation, tool-selection and refusal targets; size of the evaluation set; who reviews it. | Analyst | A-AIQ-01–A-AIQ-04 | M9 exit | PO + ENG | 🔴 | **Pending** | Structural guards verified in [Spike 5](../validation/cross-domain-ai-spike.md) & [Spike 6](../validation/resilience-spike.md); live LLM baseline still gated on `GEMINI_API_KEY`. Formal exit thresholds Pending PO + ENG. |
| <a id="oq-45"></a>OQ-45 | Per-user **AI usage limits** (messages/day, tokens) and a monthly cost budget (risk "Cost growth from model usage"). Elevated in priority by platform-owned API key (`DEC-11`). | Analyst | AI-16, A-OBS-03 | M9 | PO | 🟠 | **Pending** | Token usage measured in M0 Spike 1 & 5; limits Pending PO. |
| <a id="oq-46"></a>OQ-46 | **Advice boundary:** a legal definition of a permitted "personalised observation" (AI-12) versus regulated personalised investment advice in India. Includes required disclaimers and refusal wording. | Analyst | AI-10, AI-12, BR-13, A-SEC-25 | M9 (launch gate) | LEGAL | 🔴 | **Pending** | Required prior to M9 exit / launch. |
| <a id="oq-47"></a>OQ-47 | Supported UI and AI **languages** (English only?) and supported locales. | Analyst | IAM-04, A-NFR-13 | M1 | PO | 🟢 | **Pending** | Awaiting PO confirmation. |
| <a id="oq-48"></a>OQ-48 | Should AI responses **stream**? Is a **user feedback** control (thumbs up/down) required? §16.1 measures "user feedback", but no FR defines one. | Analyst | AI-01, A-PA-04 | M9 | PO | 🟢 | **Pending** | Awaiting PO input prior to M9. |
| <a id="oq-49"></a>OQ-49 | The list of "**supported financial calculations**" (AI-11). §7.2 gives examples only: returns, savings rate, allocation percentages, cash flow. | Analyst | AI-11, BR-09 | M9 | PO | 🟠 | **Pending** | Awaiting PO input prior to M9. |

### 2.8 Scope and release

| ID | Question / decision needed | Origin | Related | Blocks | Owner | Sev. | Status | Decision / Blocker |
|---|---|---|---|---|---|---|---|---|
| <a id="oq-51"></a>OQ-51 | §5.3 mentions "**ten** possible AI capabilities", but the §6.7 table lists **eleven**. Which list is authoritative? (No functional impact on MVP.) | Analyst | §5.3, §6.7 | — | PO | 🟢 | **Pending** | Minor clerical confirmation. |
| <a id="oq-56"></a>OQ-56 | **Launch-blocker status of Should/Could items** that appear in §5.1 MVP scope (e.g. EXP-09 budgets, NEWS-04 watchlist, DASH-05 charts, EXP-05 Excel). §5.3 only says advanced AI items are *not* launch blockers. | Analyst | All Should/Could | M10 | PO | 🟠 | **Pending** | Awaiting PO cutline decision. |
| <a id="oq-57"></a>OQ-57 | Confirm these are **out of scope** (not mentioned in the BRD): MFA, notifications/alerts, recurring transactions, split transactions, receipts/attachments, manual holdings/asset/liability entry, shared or household accounts, admin console, non-English languages. | Analyst | — | — | PO | 🟢 | **Pending** | Awaiting PO confirmation. |

---

## 3. Risk register

### 3.1 Risks stated in the BRD (§18). Keys assigned by the analyst

| Key | Risk (BRD) | Impact (BRD) | Mitigation (BRD) | Requirements at risk |
|---|---|---|---|---|
| R-01 | MCP provider incompatibility | Integration delay or inability to connect | Prototype protocol/auth early; adapter boundary; fallback/manual experience | PORT-*, MCP-*, AI-03, DASH-02 |
| R-02 | Provider data gaps or stale values | Incorrect user understanding | Expose provenance/freshness; no fabrication; validate calculations | PORT-02/04/07, BR-04, BR-12 |
| R-03 | Automatic transaction data unavailable | Desired automation cannot launch | Manual and CSV/Excel first | EXP-11 |
| R-04 | AI hallucination or incorrect arithmetic | Financial misinformation | Deterministic tools, grounding, citations, evaluation, uncertainty language | AI-02–AI-06, AI-11, BR-09, BR-12 |
| R-05 | Cross-user data leakage | Severe privacy/security incident | User scope at every service; security tests; token isolation; audit | BR-01, AC-02 |
| R-06 | Prompt injection through news/tool data | Unsafe tool use or disclosure | Untrusted content handling; allowlists; no model authority over permissions | AI-16, A-SEC-21/23 |
| R-07 | Third-party API outages/rate limits | Degraded features | Timeouts, retries, circuit breakers, caching, stale states | MCP-05, BR-16 |
| R-08 | Cost growth from model usage | Unpredictable operating cost | Usage limits, token monitoring, caching, prompt efficiency | AI-* ([OQ-45](#oq-45)) |
| R-09 | News licensing restrictions | Legal or product limitation | Store permitted metadata/summaries; attribute; review terms | NEWS-01/02 |
| R-10 | Regulatory ambiguity | Launch or business-model risk | Legal/compliance review before aggregation or advice-like features | AI-10/12, EXP-11 |

### 3.2 Additional risks identified by the analyst

| Key | Risk | Likelihood | Impact | Proposed mitigation | Linked OQ / DEC |
|---|---|---|---|---|---|
| R-11 | **INDmoney MCP may not support multi-tenant, server-side use.** Public descriptions point to personal desktop AI clients and consumer OTP/MPIN sign-in. Terms may not allow a third-party platform. If so, **13 Must requirements** (PORT-01/02/04/07/08/09 and MCP-01–07), plus AI-03 and DASH-02, cannot be delivered as written. | High (unverified) | High | Gated by **M0 Spike 2** (`DEC-14`). Keep provider behind an adapter interface; design fallback/re-baseline path before M6. | OQ-06, OQ-07, DEC-14 |
| R-12 | **Microservices operational & distributed-systems complexity from day one** (`DEC-01` departs from BRD A.1 modular monolith). Adds inter-service identity propagation, DB-per-service cross-domain aggregation, RabbitMQ broker operations, distributed tracing, and latency on multi-tool AI calls. | High (accepted trade-off) | Medium | Validate cross-service REST identity propagation in M0 Spike 4; enforce strict OpenAPI contracts, local Docker Compose parity (`DEC-04`), circuit breakers, and distributed tracing from M1. | OQ-01, DEC-01, DEC-03, DEC-05 |
| R-13 | **No FX source** means consolidated INR+USD figures cannot meet BR-15 even with INR selected as default (`DEC-12`). | High | Medium | Select a sourced FX provider before M3/M7, or show per-currency totals with no conversion until sourced FX is integrated. | OQ-12, DEC-12 |
| R-14 | **No liability or asset-entry mechanism**: DASH-07 and BR-05 can only ever show partial net worth. | High | Low–Medium | Check INDmoney liability coverage in M0 Spike 2; label net worth "partial"; confirm manual entry scope. | OQ-37 |
| R-15 | **Advice-boundary exposure:** "personalised observations" about holdings could be read as regulated investment advice. | Medium | High | Legal review before Phase 4 exit. Refusal evaluation set. Disclaimers. | OQ-46 |
| R-16 | **Cross-border processing of financial data** sent to Gemini prompts, plus Indian data-protection obligations. | Medium | High | Data minimisation in prompts. Review residency and transfer terms. Region choice. | OQ-04, OQ-53 |
| R-17 | **Framework maturity:** Spring AI support for the Gemini Developer API (API-key) path and for MCP client auth/transport may require specific versions. | Medium | Medium | Validate in M0 Spikes 1 & 2; pin exact compatible versions before M1. | OQ-02 |
| R-18 | **Unapproved BRD** with unassigned owners invites scope churn during build. | Medium | Medium | Name owners; approve Final Architecture and remaining OQ answers after M0. | OQ-50 |
| R-19 | **Undefined acceptance thresholds** (AI quality, NFR SLOs) mean Phases 4 and 5 cannot exit objectively. | High | Medium | Collect empirical metrics during M0 Spikes 1/4/5/6 and agree thresholds before M1/M9. | OQ-05, OQ-44 |
| R-20 | **Sensitive data accumulating in chat history**: tool outputs stored with conversations conflict with memory minimisation and make deletion harder. | Medium | Medium | Store references or redacted summaries; cascade deletion via async workflow; define retention policy. | OQ-43, OQ-22 |
| R-21 | **Savings and cash-flow semantics:** `DEC-13` defines five separate transaction types, reducing core ambiguity, but exact formula inclusion/netting rules for `refund`, `transfer`, and `investment_contribution` still need confirmation. | Medium (reduced by DEC-13) | Medium | Confirm `OQ-26` exact calculation formulas before M3/M7. | OQ-25, OQ-26, DEC-13 |
| R-22 | **NEWS-05 depends on data that may be missing** (no portfolio, watchlist only "Should"). | Medium | Medium | Promote watchlist (`NEWS-04`) to Must or make `NEWS-05` conditional after M0 Spike 2. | OQ-39 |

---

## 4. Assumptions register

### 4.1 Assumptions stated in the BRD (§17)

| Key | Assumption (BRD) | Status after M0 Prep |
|---|---|---|
| BA-01 | The user has access to a Gemini API key and will configure it securely for the backend. | Clarified by [DEC-11](../decisions/decision-register.md#dec-11): platform-managed server-side API key. |
| BA-02 | The initial product is a web application; mobile is a later client of the same backend APIs. | Active. |
| BA-03 | External investment access remains read-only. | Active. |
| BA-04 | PostgreSQL is the primary relational database; Redis is used for cache/session or rate-limit needs where justified. | Confirmed by [DEC-05](../decisions/decision-register.md#dec-05) (DB per service) and [DEC-06](../decisions/decision-register.md#dec-06). |

### 4.2 Working assumptions made in this analysis (need confirmation)

| Key | Assumption | Where used | Confirm via |
|---|---|---|---|
| AS-01 | BR-03 per-user consent applies to **user-account** connections (INDmoney, future aggregators), not to a platform-level news feed. | business-rules.md | OQ-08 |
| AS-02 | MVP net worth is always labelled **partial** (no liability source). | BR-05 | OQ-37 |
| AS-03 | DASH-08 "key widgets" = every widget that shows provider-derived data. | FR §3 | PO |
| AS-04 | MVP "financial goals/context" = user-stated goals saved as approved memory only. No goal tracking or projections. | FR §7.1 | PO |
| AS-05 | AI-06 "bounded form" = tool allowlist and execution limits (AI-16). | FR §7 | PO |
| AS-06 | BR-09 ("should") is treated as **mandatory**, in line with the §17 constraint. | BR-09 | PO |
| AS-07 | For Should/Could items, the BRD inline note is the acceptance condition. | acceptance-criteria.md §3.1 | OQ-56 |
| AS-08 | Frontend and E2E testing use Vitest + Playwright (the BRD names backend test tools only). | NFR §7 | ENG |
| AS-09 | Capabilities the BRD does not mention are out of scope. | FR §11.1 | OQ-57 |
| AS-10 | Candidate services map 1:1 to the BRD Appendix A.2 module boundaries. | RTM | DEC-01 / Post-M0 Architecture |
| AS-11 | Phase 0 analysis and M0 technical spikes (#1–#6) are formally closed in [m0-final-report.md](../validation/m0-final-report.md); blocked live external-provider tests carry forward as explicit pre-integration gates in `M6`, `M8`, and `M9`. | Roadmap / Validation Plan | M0 Closure Review |

---

## 5. Internal BRD inconsistencies (flagged, not corrected)

As instructed, the BRD has **not** been changed. Resolutions recorded via the Decision Register are noted below.

| Key | Inconsistency | Locations | Current status / suggested resolution |
|---|---|---|---|
| I-01 | "Ten possible AI capabilities" vs eleven rows in the capability table | §5.3 vs §6.7 | Pending — treat §6.7 as authoritative ([OQ-51](#oq-51)). |
| I-02 | BR-09 says calculations "should" be deterministic; §17 says the AI "must not be the source of truth". | §10 vs §17 | Pending — treat as must (AS-06). |
| I-03 | NEWS-05 (Must) depends on NEWS-04 (Should). | §6.5 | Pending ([OQ-39](#oq-39)). |
| I-04 | EXP-01's required fields leave out currency, but §9.3 validates currency and BR-15 requires explicit currency. | §6.4, §9.3, §10 | Partially resolved (`DEC-12` defaults to `INR`); confirm mandatory field rule ([OQ-28](#oq-28)). |
| I-05 | §9.3 allows saving accepted rows; §15 forbids *silent* partial commit. | §9.3 vs §15 | Pending — explicit-confirmation partial commit ([OQ-30](#oq-30)). |
| I-06 | §7.2 lists "financial goals/context" tools, but goals are a Later capability. | §7.2 vs §5.2/§6.7 | Pending (AS-04). |
| I-07 | §8.2 is titled "Financial News **MCP**", but NEWS-01 says "configured provider(s)" and §1.1 permits non-MCP APIs. | §8.2, §6.5, §1.1 | Blocked on M0 Spike 3 ([OQ-08](#oq-08)). |
| I-08 | "The **user's** Gemini API key" vs a server-side platform secret. | §7.1, §17 | **Resolved** by [DEC-11](../decisions/decision-register.md#dec-11) (platform-managed server-side API key). |
| I-09 | BR-14 "prefer UTC instants" vs transaction *dates* being calendar dates that drive monthly totals. | §10, EXP-08 | Pending — store transaction date as a local date and event timestamps as UTC ([OQ-34](#oq-34)). |
| I-10 | The Phase 0 brief asks for microservice mapping; BRD A.1 recommends a modular monolith. | Brief vs Appendix A.1 | **Resolved** by [DEC-01](../decisions/decision-register.md#dec-01) (physical microservices from day one; documented BRD deviation). |
| I-11 | A-MEM-01 keeps "relevant tool outputs" in history; A-MEM-05 says not to copy sensitive data into long-lived memory. | §7.3 | Pending ([OQ-43](#oq-43)). |
| I-12 | IAM-06 (account data export) is Must; EXP-12 (transaction export) is Should, yet account export would normally include transactions. | §6.1 vs §6.4 | Pending ([OQ-20](#oq-20)). |
