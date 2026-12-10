# FinMind — Development Roadmap

| Field | Value |
|---|---|
| Source | BRD v1.0 §5 (Scope), §6.7 (AI phasing), §19 (Release Roadmap), Appendix A, Appendix B.1 (Recommended technical spikes) |
| Status | Draft for product-owner and engineering approval |

---

## 1. Roadmap structure and alignment with BRD §19

BRD §19 defines **seven release phases** (Phase 0 through Phase 6). To make delivery independently testable and keep external-provider risk from stalling core work, this roadmap breaks those phases into **12 independently deliverable modules (`M0`–`M11`)**.

- **BRD Phases (0–6)** are confirmed baseline milestones from BRD §19.
- **Modules (`M0`–`M11`)** are an analyst decomposition into independently deliverable, testable increments. They can be built inside a single modular monolith (BRD Appendix A.1 recommendation) or as separate services, pending [OQ-01](open-questions.md#oq-01).
- BRD §19 explicitly notes: *"Phases may overlap where dependencies permit. Provider validation should occur early, before the UI or business requirements become dependent on unverified external data."*
- **No timelines or sprint durations are invented** because team size, staffing and spike outcomes are unknown. Sequencing is driven by technical dependencies and risk reduction.

| BRD §19 Phase | Roadmap Modules | Primary objective |
|---|---|---|
| Phase 0 — Validation | **M0** | Technical spikes (B.1 #1–#6), provider capability matrix, architecture & product-owner decisions |
| Phase 1 — Platform foundation | **M1, M2** | Auth, profile, web shell, observability, consent management, encrypted token storage & audit trail |
| Phase 2 — Core finance | **M3, M4, M5, M6, M7** | Manual expenses, CSV/Excel import, budgets & spending analytics, read-only INDmoney portfolio, overview dashboard |
| Phase 3 — News intelligence | **M8** | India/US financial news, search, filters, watchlist and portfolio/watchlist relevance matching |
| Phase 4 — AI CFO MVP | **M9** | Spring AI + Gemini orchestration, user-scoped deterministic tools, persistent conversations, approved memory, AI evaluation gate |
| Phase 5 — Hardening and launch | **M10** | Account deletion & data export, security/penetration testing, performance/resilience testing, compliance sign-off, production launch |
| Phase 6 — Expansion | **M11** | Post-MVP `Later` capabilities (automatic transaction retrieval, monthly AI reports, anomaly detection, goals/FIRE, education, mobile, extra providers) |

---

## 2. Module dependency graph and parallel tracks

```mermaid
flowchart LR
    M0["M0: Validation & Spikes"]
    M1["M1: Identity, Profile & Platform"]
    M2["M2: Consent & Audit Framework"]
    M3["M3: Manual Expenses & Income"]
    M4["M4: CSV & Excel Import"]
    M5["M5: Budgets & Spending Analytics"]
    M6["M6: Portfolio & INDmoney MCP"]
    M7["M7: Overview Dashboard"]
    M8["M8: Financial News & Watchlist"]
    M9["M9: AI CFO MVP"]
    M10["M10: Data Rights, Hardening & Launch"]
    M11["M11: Post-MVP Expansion"]

    M0 --> M1
    M0 -. "INDmoney spike (OQ-06)" .-> M6
    M0 -. "News spike (OQ-08)" .-> M8
    M0 -. "Gemini spike (OQ-02/13)" .-> M9

    M1 --> M2
    M1 --> M3
    M3 --> M4
    M3 --> M5
    M2 --> M6
    M3 --> M7
    M5 --> M7
    M6 -. "Portfolio widgets" .-> M7

    M1 --> M8
    M6 -. "Holdings for matching" .-> M8

    M3 --> M9
    M5 --> M9
    M6 -. "Portfolio tools" .-> M9
    M8 --> M9

    M4 --> M10
    M7 --> M10
    M9 --> M10
    M10 --> M11
```

*Solid arrows = hard dependencies. Dashed arrows = gated or pluggable dependencies (M7, M8 and M9 can begin development using expense/watchlist data and plug in portfolio widgets/matching/tools once M6 is validated and built).*

### Parallelism opportunities (once M0 & M1 are complete)

1. **Track A — Core Expenses (zero external-provider risk):** `M3 → M4` and `M3 → M5 → M7 (expense & cash-flow widgets)`. Delivers immediate standalone value and validates graceful degradation (`BR-16`, `AC-16`).
2. **Track B — External Integrations (gated by M0 spikes):** `M2 → M6` (INDmoney portfolio) and `M8` (India/US News & Watchlist).
3. **Track C — AI CFO & Launch:** `M9` (can start scaffolding Spring AI + expense tools right after `M3/M5`, then add portfolio tools after `M6` and news tools after `M8`) → `M10` → `M11`.

---

## 3. Detailed module plan

### M0 — Validation, Technical Spikes & Decision Freeze *(BRD Phase 0)*

| Field | Detail |
|---|---|
| **Goal** | Retire the highest technical and provider risks before full architecture lock-in or application build. |
| **BRD Requirements** | `MCP-01` (initial discovery), `MCP-02` (auth feasibility), `A-ORC-01`–`A-ORC-05` (feasibility), `A-NMC-01`, `A-AIQ-01` (seed evaluation set). |
| **Required Spikes (BRD Appendix B.1)** | 1. Minimal Spring Boot + Spring AI + Gemini Developer API (structured output & tool calling).<br>2. Spring AI MCP Client ↔ INDmoney MCP using real transport & auth (confirm multi-tenant server-side feasibility).<br>3. Candidate News provider (MCP or REST) for India/US metadata, attribution, timestamps & search.<br>4. User-scoped expense tool proof proving cross-user isolation (`BR-01`).<br>5. Cross-domain test combining 1 portfolio tool + 1 news tool + 1 deterministic expense/analytics tool.<br>6. Failure & safety test: Gemini/MCP timeouts, malformed tool responses, stale data, prompt-injection content. |
| **Candidate Services** | Throwaway/spike prototypes only (no production code). |
| **Decisions to Resolve Before Exiting M0** | 🔴 [OQ-01](open-questions.md#oq-01) (monolith vs microservices), 🔴 [OQ-02](open-questions.md#oq-02) (Java/Spring Boot/Spring AI versions), 🔴 [OQ-06](open-questions.md#oq-06) & 🔴 [OQ-07](open-questions.md#oq-07) (INDmoney MCP compatibility & capability map), 🔴 [OQ-08](open-questions.md#oq-08) (News provider), 🟠 [OQ-13](open-questions.md#oq-13) & 🔴 [OQ-14](open-questions.md#oq-14) (Gemini model & key ownership), 🔴 [OQ-50](open-questions.md#oq-50) (named owners & BRD sign-off). |
| **Exit Criteria** | All 6 spikes completed and recorded; versioned INDmoney capability matrix (`PAC-15`); News provider & licensing documented; architecture decision (OQ-01) and critical PO decisions recorded. |

> [!WARNING]
> **De-risking contingency for INDmoney MCP ([R-11](open-questions.md#32-additional-risks-identified-by-the-analyst)):** If Spike #2 shows that INDmoney MCP cannot be legally or technically connected from a multi-tenant web backend, **stop and re-baseline** `PORT-*` and `MCP-*` with the product owner before building `M6`. Tracks `M1–M5`, `M7` (cash-flow overview), `M8` (news + watchlist) and `M9` (expense + news AI CFO) can still proceed cleanly while an alternative portfolio provider or strategy is selected.

---

### M1 — Platform Foundation, Identity, Profile & Web Shell *(BRD Phase 1)*

| Field | Detail |
|---|---|
| **Goal** | Establish secure user identity, tenant-isolation enforcement, shared money/time/error primitives, CI/CD, observability and the responsive web navigation shell. |
| **Depends on** | `M0` (architecture & version decisions). |
| **BRD Requirements** | `IAM-01`, `IAM-02`, `IAM-03`, `IAM-04`, `IAM-05`; `BR-01`, `BR-14`; `A-SEC-01`–`A-SEC-06`, `A-SEC-07`/`08`/`10` (baseline), `A-NFR-09`, `A-NFR-10`, `A-NFR-11`, `A-NFR-13`, `A-OBS-01`–`A-OBS-06`, `A-ERR-08`, `A-ERR-11`, `A-UX-01`, `A-UX-02`, `A-UX-07`, `A-UX-08` (auth, onboarding, settings shell). |
| **Candidate Services** | `identity-service`, `platform-common`, responsive web application shell. |
| **Blocking Decisions** | 🔴 [OQ-01](open-questions.md#oq-01), 🔴 [OQ-03](open-questions.md#oq-03) (session/token strategy), 🟠 [OQ-04](open-questions.md#oq-04) (dev/staging envs), 🟠 [OQ-15](open-questions.md#oq-15) (email provider), 🟠 [OQ-17](open-questions.md#oq-17) (password policy), 🟠 [OQ-18](open-questions.md#oq-18) (Google linking), 🟢 [OQ-19](open-questions.md#oq-19), 🟠 [OQ-23](open-questions.md#oq-23) (ToS/Privacy consent), 🟠 [OQ-24](open-questions.md#oq-24) (roles), 🟢 [OQ-47](open-questions.md#oq-47) (locales). |
| **Verification & Exit Criteria** | `AC-01`, `AC-02` (profile/session isolation), `PAC-01`, `PAC-02`, `PAC-03`; CI pipeline with SAST/SCA/secret scanning and architecture boundary tests (`T-ARCH`); log-redaction test (`T-SEC-SECRETS`) passes. |

---

### M2 — Consent Management, Connections Framework & Audit Trail *(BRD Phase 1)*

| Field | Detail |
|---|---|
| **Goal** | Provide purpose-specific consent capture/revocation, encrypted provider-token storage and a redacted audit trail before any external provider connects. |
| **Depends on** | `M1`. |
| **BRD Requirements** | `IAM-07`; `BR-03`, `BR-01`; `A-SEC-09`, `A-SEC-13`–`A-SEC-16`, `A-MCS-02`, `A-MCS-07`. |
| **Candidate Services** | `consent-service`, `platform-common` (audit-event store, KMS token encryption). |
| **Blocking Decisions** | 🟢 [OQ-54](open-questions.md#oq-54) (user-visible audit events & retention); legal wording for consent disclosures ([OQ-53](open-questions.md#oq-53)). |
| **Verification & Exit Criteria** | `AC-18` (framework verified with mock/stub provider), `AC-02` (consent isolation), `AC-15` (encrypted token storage & log redaction); `T-CONSENT`, `T-SEC-ISO`, `T-SEC-SECRETS` pass. |

---

### M3 — Manual Expense & Income Management *(BRD Phase 2)*

| Field | Detail |
|---|---|
| **Goal** | Deliver full manual transaction tracking, configurable categories, filtered history, deterministic monthly cash-flow calculations and transaction export, completely independent of external providers. |
| **Depends on** | `M1`. |
| **BRD Requirements** | `EXP-01`, `EXP-02`, `EXP-03`, `EXP-07`, `EXP-08`, `EXP-12` *(Should)*; `BR-01`, `BR-06`, `BR-09`, `BR-14`, `BR-15` (explicit currency), `BR-16`; `A-DQ-02`–`A-DQ-04`. |
| **Candidate Services** | `expense-service`, `platform-common` (decimal money & local-date utilities). |
| **Blocking Decisions** | 🔴 [OQ-12](open-questions.md#oq-12) (currency rules), 🔴 [OQ-22](open-questions.md#oq-22) (deleted-transaction retention design), 🔴 [OQ-25](open-questions.md#oq-25) (transaction types incl. transfers/SIPs), 🟠 [OQ-27](open-questions.md#oq-27) (income categories & category deletion), 🔴 [OQ-28](open-questions.md#oq-28) (multi-currency entry/totals), 🔴 [OQ-34](open-questions.md#oq-34) (reporting period & local date). |
| **Verification & Exit Criteria** | `AC-03`, `AC-05` (cash-flow totals), `AC-16` (manual workflows operate with zero external-provider dependency), `PAC-08`; `T-EXP`, `T-SEC-ISO` pass. |

---

### M4 — CSV Import Pipeline (and Progressive Excel Import) *(BRD Phase 2)*

| Field | Detail |
|---|---|
| **Goal** | Enable safe bulk ingestion of transactions with column mapping, locale-aware validation, duplicate detection, preview-before-commit and downloadable rejection reports. |
| **Depends on** | `M3`. |
| **BRD Requirements** | `EXP-04`, `EXP-06`, `EXP-05` *(Should — progressive after parser & format validation)*; `BR-07`, `BR-08`; `A-IMP-01`–`A-IMP-08`, `A-DQ-06`, `A-ERR-06`, `A-ERR-07`. |
| **Candidate Services** | `expense-service`. |
| **Blocking Decisions** | 🟠 [OQ-29](open-questions.md#oq-29) (CSV limits, formats, sign conventions), 🟠 [OQ-30](open-questions.md#oq-30) (partial-commit rule), 🟠 [OQ-31](open-questions.md#oq-31) (duplicate matching rule & configurability), 🟢 [OQ-32](open-questions.md#oq-32) (Excel spec for progressive delivery). |
| **Verification & Exit Criteria** | `AC-04`, idempotency and rejection-report tests; `T-IMP` passes. *(Excel `EXP-05` can ship as a sub-increment inside M4 or follow after CSV sign-off.)* |

---

### M5 — Budgets & Spending Analytics *(BRD Phase 2)*

| Field | Detail |
|---|---|
| **Goal** | Provide informational monthly category/overall budgets, spending breakdowns and month-over-month comparisons with incomplete-period disclosure. |
| **Depends on** | `M3`. *(Can run in parallel with `M4`.)* |
| **BRD Requirements** | `EXP-09` *(Should — listed in §5.1 MVP)*, `EXP-10` *(Must)*; `BR-06`, `BR-09`. |
| **Candidate Services** | `expense-service`, `analytics-service`. |
| **Blocking Decisions** | 🟢 [OQ-33](open-questions.md#oq-33) (budget rollover/alerts), 🔴 [OQ-34](open-questions.md#oq-34) (incomplete-period detection). |
| **Verification & Exit Criteria** | `PAC-09`, `EXP-09` inline acceptance; `T-BUD` and deterministic calculation unit tests pass. |

---

### M6 — Read-Only Portfolio & INDmoney MCP Integration *(BRD Phase 2, Gated by M0)*

| Field | Detail |
|---|---|
| **Goal** | Connect authorised users to INDmoney MCP strictly read-only, map supported holdings and market data to canonical models with provenance/freshness, and enforce safe disconnect/revocation and resilience policies. |
| **Depends on** | `M0` (Spike #2 go-decision), `M2` (consent & encrypted token storage). |
| **BRD Requirements** | `PORT-01`–`PORT-09`, `MCP-01`–`MCP-07`; `BR-01`, `BR-02`, `BR-03`, `BR-04`, `BR-09`, `BR-12`, `BR-16`; `A-MCS-01`–`A-MCS-07`, `A-DQ-01`, `A-DQ-05`, `A-ERR-01`, `A-ERR-04`, `A-ERR-05`. |
| **Candidate Services** | `portfolio-service`, `consent-service`, `analytics-service`. |
| **Blocking Decisions** | 🔴 [OQ-06](open-questions.md#oq-06) (MCP auth/multi-tenancy), 🔴 [OQ-07](open-questions.md#oq-07) (capability map & history depth), 🟠 [OQ-10](open-questions.md#oq-10) (market data source & delay classes), 🟠 [OQ-11](open-questions.md#oq-11) (instrument normalisation & sector source), 🟠 [OQ-35](open-questions.md#oq-35) (refresh cadence & stale threshold), 🟠 [OQ-36](open-questions.md#oq-36) (return/P&L methods), 🟠 [OQ-38](open-questions.md#oq-38) (disconnect data-cleanup policy). |
| **Verification & Exit Criteria** | `AC-06`, `AC-07`, `AC-08` (read-only allowlist & zero write paths), `AC-15`, `AC-16`, `AC-18`, `PAC-07`, `PAC-15`, `PAC-16`; `T-PORT`, `T-MCP-C`, `T-RES`, `T-ARCH`, `T-SEC-ISO` pass. |

---

### M7 — Financial Overview Dashboard *(BRD Phase 2)*

| Field | Detail |
|---|---|
| **Goal** | Assemble the single point-of-entry dashboard combining cash flow, savings, trends, available portfolio summary/allocation and net-worth components, with explicit provenance, freshness and partial-data labelling. |
| **Depends on** | `M3`, `M5`, and `M6` *(expense/cash-flow widgets can be delivered first; portfolio widgets plug in when `M6` completes)*. |
| **BRD Requirements** | `DASH-01`–`DASH-08`; `BR-04`, `BR-05`, `BR-06`, `BR-09`, `BR-15`, `BR-16`; `A-UX-02`–`A-UX-06`. |
| **Candidate Services** | `analytics-service` (+ web dashboard). |
| **Blocking Decisions** | 🔴 [OQ-12](open-questions.md#oq-12) (FX rate source for mixed INR/USD totals), 🟠 [OQ-26](open-questions.md#oq-26) (excluded savings categories), 🟠 [OQ-37](open-questions.md#oq-37) (assets/liabilities beyond provider & net-worth labelling). |
| **Verification & Exit Criteria** | `AC-05`, `AC-06`, `PAC-05`, `PAC-06`; `T-DASH` and chart accessibility (`A11Y`) tests pass. |

---

### M8 — Financial News & Market Intelligence *(BRD Phase 3, Gated by M0)*

| Field | Detail |
|---|---|
| **Goal** | Deliver India and US financial news with source attribution, publication/event timestamps, search/filters, user watchlist and explainable non-causal relevance matching to holdings/watchlist. |
| **Depends on** | `M0` (Spike #3 news provider selection), `M1`; optional `M6` (for holding-based matching; watchlist matching works independently). |
| **BRD Requirements** | `NEWS-01`–`NEWS-07` *(Must/Should)*, `NEWS-08` & `NEWS-09` *(Could — optional)*; `BR-01`, `BR-11`, `BR-14`; `A-NMC-01`–`A-NMC-05`, `A-MCS-03`–`A-MCS-07` *(if MCP)*, `A-ERR-02`. |
| **Candidate Services** | `news-service` (reads symbol list from `portfolio-service` when available). |
| **Blocking Decisions** | 🔴 [OQ-08](open-questions.md#oq-08) (provider, MCP vs REST, licensing, consent), 🟠 [OQ-09](open-questions.md#oq-09) (summary source & storage rights), 🟠 [OQ-11](open-questions.md#oq-11) (company/ticker normalisation), 🟠 [OQ-39](open-questions.md#oq-39) (watchlist priority vs NEWS-05), 🟠 [OQ-40](open-questions.md#oq-40) (matching logic & threshold), 🟢 [OQ-41](open-questions.md#oq-41) ("breaking" recency threshold). |
| **Verification & Exit Criteria** | `AC-09`, `AC-10`, `PAC-10`; `T-NEWS` (adapter contract, matching unit tests, attribution & outage resilience) passes. |

---

### M9 — AI CFO MVP *(BRD Phase 4)*

| Field | Detail |
|---|---|
| **Goal** | Deliver the conversational AI CFO via Spring AI and Google Gemini with user-scoped deterministic tools across expenses, portfolio and news, persistent conversations, user-approved financial memory, safety guardrails and a passing AI evaluation suite. |
| **Depends on** | `M0` (Spikes #1, #4, #5, #6), `M3`, `M5`, `M6` *(for portfolio tools)*, `M8` *(for news tools)*. *(Scaffolding + expense tools can begin right after `M3/M5`.)* |
| **BRD Requirements** | `AI-01`–`AI-07`, `AI-10` *(Should)*, `AI-11`–`AI-16`, `PORT-09` *(AI guardrail)*; `BR-01`, `BR-02`, `BR-05`, `BR-09`, `BR-10`, `BR-11`, `BR-12`, `BR-13`, `BR-16`; `A-ORC-01`–`A-ORC-05`, `A-TOOL-01`–`A-TOOL-02`, `A-MEM-01`–`A-MEM-05`, `A-AIR-01`–`A-AIR-08`, `A-SEC-18`–`A-SEC-25`, `A-ERR-03`, `A-ERR-09`, `A-ERR-10`, `A-AIQ-01`–`A-AIQ-04`. |
| **Candidate Services** | `ai-cfo-service`, invoking read-only/deterministic tools on `analytics-service`, `expense-service`, `portfolio-service`, `news-service`, `identity-service`. |
| **Blocking Decisions** | 🟠 [OQ-13](open-questions.md#oq-13) (Gemini model & quotas), 🔴 [OQ-14](open-questions.md#oq-14) (API key ownership), 🔴 [OQ-42](open-questions.md#oq-42) (memory approval UX), 🟠 [OQ-43](open-questions.md#oq-43) (history opt-out & tool-output retention), 🔴 [OQ-44](open-questions.md#oq-44) (AI evaluation thresholds), 🟠 [OQ-45](open-questions.md#oq-45) (per-user limits & cost budget), 🔴 [OQ-46](open-questions.md#oq-46) (advice boundary & disclaimers), 🟢 [OQ-48](open-questions.md#oq-48) (streaming & feedback UI), 🟠 [OQ-49](open-questions.md#oq-49) (supported calculation catalogue). |
| **Verification & Exit Criteria** | `AC-08`, `AC-10`, `AC-11`, `AC-12`, `AC-13`, `AC-14`, `AC-15`, `AC-16`, `AC-17`, `PAC-11`–`PAC-14`, `PAC-17`, `PAC-18`; `T-AI`, `T-AI-EVAL` meets agreed quality thresholds (`OQ-44`), `T-SEC-ISO` proves zero cross-user leakage through AI tools, `T-ARCH` verifies strict read-only tool allowlist. |

---

### M10 — Data Rights, Hardening, Compliance & Production Launch *(BRD Phase 5)*

| Field | Detail |
|---|---|
| **Goal** | Complete cross-module account export and deletion workflows, verify non-functional targets (performance, availability, accessibility, security, recoverability), obtain legal/compliance sign-off and launch to production. |
| **Depends on** | `M1`–`M9` (all MVP modules feature-complete). |
| **BRD Requirements** | `IAM-06` (cross-service account deletion & data export); `A-SEC-07`–`A-SEC-12` (prod hardening & backup restore), `A-SEC-17`, `A-SEC-26` (compliance validation); `A-NFR-01`–`A-NFR-13`; `A-PA-01`–`A-PA-06`; `A-DOD-01`–`A-DOD-08`. |
| **Candidate Services** | Cross-cutting (`identity-service` orchestrator, `platform-common`, cloud infrastructure & CI/CD). |
| **Blocking Decisions** | 🟠 [OQ-04](open-questions.md#oq-04) (prod AWS region & data residency), 🟠 [OQ-05](open-questions.md#oq-05) (SLOs, load profile, RPO/RTO), 🟠 [OQ-20](open-questions.md#oq-20) (export scope/format), 🔴 [OQ-21](open-questions.md#oq-21) (deletion policy), 🔴 [OQ-22](open-questions.md#oq-22) (retention schedule), 🟢 [OQ-52](open-questions.md#oq-52) (analytics tooling), 🔴 [OQ-53](open-questions.md#oq-53) (compliance review & pen-test), 🟢 [OQ-55](open-questions.md#oq-55) (browser & WCAG matrix), 🟠 [OQ-56](open-questions.md#oq-56) (Should/Could launch-blocker cutline). |
| **Verification & Exit Criteria** | `PAC-04` (`T-DATA-RIGHTS`), load test (`PERF`), fault-injection chaos test (`AC-16`, `T-RES`), external security/penetration test, WCAG 2.2 AA & cross-browser audit, encrypted backup restore drill, legal/compliance review completed (`A-SEC-26`), all Definition of Done items (`A-DOD-01`–`A-DOD-08`) signed off by named owners (`OQ-50`). |

---

### M11 — Post-MVP Expansion *(BRD Phase 6 — Deferred)*

| Field | Detail |
|---|---|
| **Goal** | Deliver progressive enhancements documented in BRD §5.2, §6.4, §6.6 and §6.7 **only after MVP launch** and separate per-capability validation. |
| **BRD Requirements (`Later`)** | `EXP-11` (automatic transaction retrieval; constrained by `A-AGG-01`–`A-AGG-04`, [OQ-16](open-questions.md#oq-16)), `AI-08` (monthly financial summaries), `AI-09` (explainable spending anomaly detection). |
| **Other BRD §5.2 / §6.7 Planned Enhancements** | Financial goals & FIRE projections; financial education & courses; mobile application (reusing the same backend APIs); additional MCP / financial data providers. |
| **Exit Criteria** | Per BRD §19: *"Each capability separately validated and approved"* (including dedicated security, privacy, consent and legal reviews before automatic bank/transaction aggregation). |

---

## 4. Recommended implementation order and critical path

1. **Immediate Gate — Resolve Red Decisions & Run `M0` Spikes First:**
   - Assign named owners (`OQ-50`), settle modular monolith vs microservices (`OQ-01`), Gemini key ownership (`OQ-14`), and run the 6 BRD Appendix B.1 spikes — starting with **INDmoney MCP multi-tenant auth (`OQ-06`)**, **Spring AI + Gemini Developer API (`OQ-02`)**, and **News provider selection (`OQ-08`)**.
2. **Core Foundation (`M1 → M2`):**
   - Build identity, profile, tenant-isolation guardrails, observability, web shell (`M1`), followed by consent & encrypted token management (`M2`).
3. **Standalone Finance Value Early (`M3 → M4` & `M3 → M5` in parallel):**
   - Ship manual expenses, CSV import, budgets and spending analytics first. This delivers an end-to-end usable finance product independent of external providers and validates `BR-16` early.
4. **External Data Modules (`M6` & `M8` in parallel, then `M7` consolidation):**
   - Deliver INDmoney read-only portfolio (`M6`) and India/US News + Watchlist (`M8`), and complete the consolidated Overview Dashboard (`M7`) with FX/net-worth labelling rules (`OQ-12`, `OQ-37`).
5. **AI CFO MVP (`M9`):**
   - Layer Spring AI + Gemini over the already-tested deterministic calculation and data services (`M3`, `M5`, `M6`, `M8`), enforce read-only allowlists and memory approval, and gate on the AI evaluation suite (`OQ-44`) and legal advice-boundary review (`OQ-46`).
6. **Hardening & Launch (`M10`):**
   - Complete cross-service data export/deletion (`IAM-06`), security/load/resilience/accessibility verification, backup restore drill and compliance sign-off (`A-SEC-26`).
7. **Post-MVP (`M11`):**
   - Evaluate and deliver `EXP-11`, `AI-08`, `AI-09`, goals/FIRE, education, mobile and additional providers individually.
