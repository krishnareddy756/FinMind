# FinMind — Dependency-Aware Milestone Implementation Roadmap (`M1`–`M11`)

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(No timelines/sprint durations invented — dependency-ordered increments with explicit exit gates)* |
| Prerequisites | Phase 0–4 specifications reviewed & approved by Product Owner; local Docker Desktop running |
| Sequencing Principle | **Dependency-aware incremental delivery** — never build all 8 microservices simultaneously; deliver standalone zero-external-risk value (`M1→M2→M4→M5→M7`) in parallel with external provider approval gates (`DEC-14` INDmoney, `DEC-15` News, `GEMINI_API_KEY`). |

---

## 1. Milestone Dependency Graph

```mermaid
flowchart LR
    M1["M1: Monorepo Foundation<br/>libs · Docker Infra · CI"]
    M2["M2: Identity, Gateway<br/>& Frontend Auth Shell"]
    M3["M3: Consent, KMS Vault<br/>& Audit Store"]
    M4["M4: Expense Ledger &<br/>Two-Step CSV/Excel Import"]
    M5["M5: Budgets & Deterministic<br/>Spending Analytics"]
    M6["M6: Read-Only Portfolio<br/>[GATED DEC-14 / OQ-06]"]
    M7["M7: Consolidated Overview<br/>Dashboard"]
    M8["M8: Financial News &<br/>Watchlist [GATED DEC-15 / OQ-08]"]
    M9["M9: AI CFO MVP<br/>[LIVE EVAL GATED GEMINI_API_KEY]"]
    M10["M10: IAM-06 Data Rights,<br/>Hardening, AWS & Launch"]
    M11["M11: Post-MVP Expansion<br/>(EXP-11, AI-08/09, Notifications)"]

    M1 --> M2
    M2 --> M3
    M2 --> M4
    M4 --> M5
    M3 --> M6
    M4 --> M7
    M5 --> M7
    M6 -. "Pluggable portfolio widgets" .-> M7
    M2 --> M8
    M3 -. "consent.revoked.v1 (PF-01)" .-> M8
    M6 -. "Optional holding symbols" .-> M8
    M4 --> M9
    M5 --> M9
    M6 -. "Portfolio AI tools" .-> M9
    M8 -. "News AI tools" .-> M9
    M3 & M4 & M5 & M7 & M9 --> M10
    M10 --> M11
```

---

## 2. Detailed Milestone Specifications (`M1`–`M11`)

### M1 — Monorepo Foundation, Common Engineering Standards, Docker Infrastructure & CI
- **Scope:** Establish the multi-module Maven reactor (`pom.xml`), 4 narrow non-domain shared libraries (`libs/*`), local Docker Compose `infra` profile (`postgres` 7 DBs + 7 roles, `redis`, `rabbitmq`, `mailpit`), frontend Vite/React/TS scaffold, contract-validation tooling, and GitHub Actions CI skeleton.
- **Services Involved:** None full-featured yet (`libs/finmind-common-{finance,web,security,messaging}`, `infra/docker/`, `scripts/`, `frontend/` empty shell).
- **Prerequisites:** Phase 4 Blueprint approval; named owners (`OQ-50`); Docker Desktop running locally.
- **Exact Deliverables:** Root `pom.xml` (Boot `4.2.0` + Spring Cloud `2026.0.0` + Spring AI `2.1.0` BOMs + Enforcer + Spotless); 4 `libs/*` modules with unit tests; `infra/docker/docker-compose.yml` (`infra` profile) + `01-init-databases-and-roles.sql`; `scripts/validate-contracts.py`; `.github/workflows/{contracts-and-docs,security-scan,backend-ci,frontend-ci}.yml`; frontend `package.json` + `openapi-typescript` codegen script.
- **Tests:** `libs/*` unit tests (money decimal precision, RFC 9457 error envelope, `SecretRedactingConverter`, JSON Schema Draft 2020-12 envelope validator); **M1 runtime compatibility smoke tests** verifying Flyway `12.11.0`, Testcontainers `2.0.5` (Postgres 16, RabbitMQ 4, Redis 7), Resilience4j `2.4.0` core/Spring Cloud CircuitBreaker, Vite `8.4.x`, and TypeScript `5.9`/`7.0` + ESLint.
- **Acceptance Criteria:** `A-NFR-09`, `A-NFR-10`, `A-NFR-11`, `A-SEC-08`, `AC-15` (Gitleaks + log redaction baseline).
- **Dependencies:** Phase 0–4 completion.
- **Exit Gates:** `./mvnw verify` green across `libs/*`; Docker `infra` profile boots all 4 infra containers healthy with 7 isolated PostgreSQL DBs/roles; CI contract + secret-scan workflows pass; Boot `4.2.0` vs fallback `3.5.16` and TS `5.9` vs `7.0` runtime verification formally closed (`OQ-02`).
- **Known External Blockers:** None (zero external provider keys required).

### M2 — Identity, API Gateway & Frontend Authentication Shell
- **Scope:** Full authentication (`IAM-01`–`IAM-05`), Google OIDC login/verified linking, asymmetric JWT/JWKS, rotating refresh sessions + Redis `id:rev:<jti>`, User Profile (`INR` default), `api-gateway` edge routing/rate-limiting/forged-header stripping, and React auth + onboarding + responsive navigation shell (`A-UX-01`/`07`).
- **Services Involved:** `identity-service` (`identity_db`, 9 tables), `api-gateway` (Redis `gw:*`), `frontend/` (`auth/`, `onboarding/`, `settings/profile+sessions`).
- **Prerequisites:** `M1` exit gate; Security/PO sign-off on `ADR-007`, `OQ-03`, `OQ-17`, `OQ-18`, `OQ-19`, `OQ-23` *(all 5 M2 security gates **Approved 10 Dec 2026**; `OQ-47` locale list remains pending for non-English expansion)*.
- **Exact Deliverables:** `identity-service` (`18` public + `1` JWKS + `1` internal `/users/me/preferences`, Flyway `V001`–`V002`, Mailpit SMTP); `api-gateway` (WebFlux routes, `/internal/**` `403` block, Redis rate limiter, JWKS + revocation check); React login/register/verify/reset/profile/sessions screens.
- **Tests:** `T-IAM`, `T-SEC-ISO` (profile/session IDOR), `T-SEC-SECRETS`, Spring Security `7.2` error-dispatch verification, Gateway `WebTestClient` header-stripping & `429` tests, Playwright auth + responsive shell E2E.
- **Acceptance Criteria:** `AC-01`, `AC-02` (IAM slice), `PAC-01`, `PAC-02`, `PAC-03`.
- **Dependencies:** `M1`.
- **Exit Gates:** End-to-end registration → Mailpit verification → login → profile edit (`ETag`/`409`) → logout (`401 TOKEN_REVOKED`) passes through `api-gateway`; forged `X-User-Id` rejected; `/internal/**` returns `403` at gateway.
- **Known External Blockers:** Production transactional email vendor (`OQ-15` — Mailpit unblocks dev/CI); Google OAuth client credentials for staging/prod.

### M3 — Consent Governance, KMS Encrypted Token Vault & Centralized Audit Store
- **Scope:** Purpose-specific read-only consent lifecycle (`IAM-07`, `BR-03`), immutable `consent_history`, KMS envelope-encrypted token vault (`A-SEC-09`), ephemeral `oauth_auth_states` (`PF-04`/`DMD-016`), internal token broker (`/internal/v1/connections/{provider}/access-token`), centralized RabbitMQ `audit.event.v1` consumer (`A-MCS-07`), and Settings > Consents & Connections UI.
- **Services Involved:** `consent-service` (`consent_audit_db`, 8 tables, **NO Redis**), `api-gateway` routes, `frontend/` (`settings/consents`).
- **Prerequisites:** `M2`; Security/PO sign-off on `ADR-008`, `PF-04` (`DMD-016`), `DMD-006` & `OQ-54` MVP scope, and gated `OQ-20`–`22`/`OQ-38` foundation *(all 4 M3 gates **Approved 11 Dec 2026**; legal export/deletion/retention/disconnect policies & `DEC-14` INDmoney remain Pending/Gated)*.
- **Exact Deliverables:** `consent-service` (`9` public + `2` internal endpoints, Flyway `V001`–`V003` incl. `REVOKE UPDATE, DELETE` on `audit_events` & `consent_history`, `CHECK NOT insights:write`, `LocalAesKmsEmulator` + `AwsKmsEnvelopeClient`, RabbitMQ `audit.event.v1` consumer, `consent.{granted,revoked}.v1` outbox publisher).
- **Tests:** `T-CONSENT`, `T-SEC-ISO`, `T-SEC-SECRETS` (zero plaintext tokens in DB/logs/responses), PostgreSQL role immutability test, `insights:write` rejection (`403`), WireMock stub provider OAuth PKCE + RFC 7009 `/revoke` test.
- **Acceptance Criteria:** `AC-18`, `AC-07` (vault & event side), `AC-15`, `AC-02`.
- **Dependencies:** `M2`.
- **Exit Gates:** Revoking consent hard-deletes `encrypted_token_secrets` atomically and emits `consent.revoked.v1`; `audit_events` ingests `identity-service` events durably via RabbitMQ; live INDmoney OAuth stays cleanly feature-flagged OFF (`DEC-14`).
- **Known External Blockers:** INDmoney commercial ToS & `/register` (`DEC-14` / `OQ-06`) gates live provider handshake ONLY — core consent/vault/audit framework finishes cleanly with mock provider!

### M4 — Expense Management & Two-Step CSV/Excel Import Pipeline
- **Scope:** Authoritative 5-type (`DEC-13`) manual transaction ledger (`EXP-01`–`03`, `EXP-07`, `EXP-08`, `EXP-12`) AND two-step CSV (`EXP-04`, `EXP-06`) + progressive Excel (`EXP-05`) import pipeline with column mapping, locale parsing, duplicate detection, preview-before-commit, idempotent commit, and downloadable rejection reports (`BR-07`, `BR-08`), emitting `expense.transactions.changed.v1` & `audit.event.v1`.
- **Services Involved:** `expense-service` (`expense_db`, 9 tables, **NO Redis, ZERO external egress**), `api-gateway` routes, `frontend/` (`expenses/`).
- **Prerequisites:** `M2` (and `M3` for audit ingestion); PO sign-off on `OQ-27` (income categories & delete rule), `OQ-28` (multi-currency rules), `OQ-29`–`32` (CSV/Excel limits, partial commit, duplicate rule config), `OQ-34` (reporting period).
- **Exact Deliverables:** `expense-service` (`19` transaction/category/summary/import endpoints + `3` internal read endpoints; Flyway `V001`–`V003`); React transaction CRUD, filtered keyset history, and multi-step Import Wizard UI.
- **Tests:** `T-EXP`, `T-IMP`, `T-SEC-ISO` (cross-user transaction/import IDOR), `T-RES` (proving 100% operation with zero external providers `AC-16`).
- **Acceptance Criteria:** `AC-03`, `AC-04`, `AC-05` (cash-flow), `AC-16`, `PAC-08`.
- **Dependencies:** `M2` *(can run in parallel with `M3`!)*.
- **Exit Gates:** Unconfirmed preview rows never appear in `/transactions` or `/expenses/summary`; duplicate candidates require explicit resolution; `POST /imports/{id}/commit` is idempotent; `expense-service` passes zero-internet-egress check.
- **Known External Blockers:** None!

### M5 — Budgets & Deterministic Spending Analytics
- **Scope:** Monthly informational category & overall budgets (`EXP-09`), deterministic spending breakdown & MoM comparison with incomplete-period disclosure (`EXP-10`), core `analytics-service` deterministic `BigDecimal` calculation engine (`BR-09`, `AI-11`), sourced FX conversion boundary (`BR-15`), and RabbitMQ `expense.transactions.changed.v1` projection refresh.
- **Services Involved:** `expense-service` (`5` `/budgets/**` + `1` internal `/budget-status`), `analytics-service` (`analytics_db`, 8 tables, Redis `ana:*`, `/analytics/**` + `6` internal `/calculations/**`), `frontend/` (`expenses/budgets`).
- **Prerequisites:** `M4`; PO sign-off on `OQ-26` (exact savings formula treatment of `REFUND`, `TRANSFER`, `INVESTMENT_CONTRIBUTION`), `OQ-33` (budget rollover), `OQ-34` (incomplete-period detection), `OQ-49` (MVP calculation catalogue), `OQ-12` (FX provider — or retain explicit `FX_UNAVAILABLE_PER_CURRENCY_ONLY`).
- **Exact Deliverables:** `expense-service` budget endpoints; `analytics-service` Flyway `V001`–`V002`, `DeterministicCalculationEngine`, `expense.transactions.changed.v1` consumer, `calculation_runs` audit log, `net_worth_components` DB-level FX provenance check; React Budgets & MoM comparison UI.
- **Tests:** `T-BUD`, pure `BigDecimal` calculation suite (`>= 90%` branch coverage), RabbitMQ projection-refresh integration test, DB-level `BR-15` FX constraint test.
- **Acceptance Criteria:** `AC-05`, `AC-17` (backend calculation engine), `PAC-06`, `PAC-09`.
- **Dependencies:** `M4`.
- **Exit Gates:** Budget utilization & MoM comparisons pass deterministic assertions and explicitly disclose partial months; `analytics-service` updates projections within seconds of transaction commit.
- **Known External Blockers:** FX provider (`OQ-12`) only affects cross-currency consolidation (INR-only & per-currency subtotals work unblocked).

### M6 — Read-Only Portfolio & Gated INDmoney MCP Integration
- **Scope:** Canonical read-only portfolio snapshots, holdings, instrument catalog, `UNCLASSIFIED` sector allocation, market data with `delayClass`, versioned capability matrix, async `portfolio.sync.requested.v1` worker, Redis stale fallback, and `PortfolioProviderAdapter` (`PORT-01`–`09`, `MCP-01`–`07`).
- **Services Involved:** `portfolio-service` (`portfolio_db`, 9 tables, Redis `port:*`), `consent-service` (token broker), `frontend/` (`portfolio/`).
- **Prerequisites:** `M3`; **HARD GATE `DEC-14` (`OQ-06`, `OQ-07`)** — written INDmoney commercial multi-tenant ToS + live Spike 2 Phase B `tools/list` verification (OR PO approval of an alternative read-only `PortfolioProviderAdapter` such as Account Aggregator FIU / CAS import); PO sign-off on `OQ-10`, `OQ-11`, `OQ-35`, `OQ-36`, `OQ-38`.
- **Exact Deliverables:** `portfolio-service` (`9` public read-only/refresh + `5` internal endpoints incl. minimized `/symbols`, Flyway `V001`–`V002`, `IndmoneyMcpAdapter` behind `PortfolioProviderAdapter`, `ReadOnlyMcpPolicy`, Resilience4j timeouts/breakers/payload cap); React Portfolio summary, holdings, allocation & connection status screens.
- **Tests:** `T-PORT`, `T-MCP-C` (contract tests on recorded/partial/malformed payloads), `T-RES` (stale fallback & outage `UNAVAILABLE`), `T-ARCH` (zero write/trade routes/tools), `T-SEC-ISO`, `AC-07` disconnect halt test.
- **Acceptance Criteria:** `AC-06`, `AC-07`, `AC-08` (portfolio side), `AC-13`, `AC-15`, `AC-16`, `AC-18`, `PAC-07`, `PAC-15`, `PAC-16`.
- **Dependencies:** `M3` + `DEC-14` approval gate.
- **Exit Gates:** Disconnected user returns `dataStatus: "UNAVAILABLE"` with `null` totals (never `0`); disconnect immediately halts syncs; zero tokens in `portfolio_db` or Redis; zero write/trade capability anywhere.
- **Known External Blockers:** 🔴 **`DEC-14` / `OQ-06` / `OQ-07` (INDmoney MCP commercial ToS, `/register` redirect policy & live `tools/list`)**.

### M7 — Consolidated Financial Overview Dashboard
- **Scope:** Full `analytics-service` `/api/v1/dashboard/{overview,cash-flow,savings,trends,allocation,net-worth}` endpoints and React Overview Dashboard combining expense cash flow, savings, trends, portfolio widgets (gracefully `UNAVAILABLE` if disconnected/ungated), partial Net Worth (`BR-05`), and per-widget `FreshnessMetadata` (`DASH-01`–`08`).
- **Services Involved:** `analytics-service`, `frontend/` (`dashboard/`).
- **Prerequisites:** `M4`, `M5` (hard); `M6` (pluggable — dashboard ships with full expense/cash-flow widgets and explicit `UNAVAILABLE` portfolio cards before `M6` clears `DEC-14`!). PO sign-off on `OQ-37` (liabilities capture/labelling).
- **Exact Deliverables:** `analytics-service` 6 `/api/v1/dashboard/**` endpoints + `portfolio.snapshot.updated.v1` & `consent.revoked.v1` consumers; React Overview Dashboard with accessible Recharts charts (`A-UX-04`), shared period filter (`DASH-06`), and all 6 UI states (`A-UX-02`).
- **Tests:** `T-DASH`, `T-RES` (portfolio down → `200 PARTIAL`), Playwright desktop+mobile + `@axe-core/playwright` chart accessibility tests.
- **Acceptance Criteria:** `AC-05`, `AC-06`, `AC-13`, `AC-16`, `PAC-05`, `PAC-06`.
- **Dependencies:** `M4`, `M5` (optional `M6`).
- **Exit Gates:** All dashboard widgets obey selected date filter (`DASH-06`), display freshness timestamps (`DASH-08`), label incomplete Net Worth `PARTIAL` (`BR-05`), and meet `A-NFR-01` p95 < `2s` under cached reads.
- **Known External Blockers:** `OQ-12` (FX provider) and `OQ-37` (liabilities) — both handled cleanly with explicit disclosures without blocking build.

### M8 — Financial News & Watchlist Intelligence
- **Scope:** India (NSE/BSE) & US (NYSE/NASDAQ) attributed news metadata feed, search, shared filters, private watchlists, optional bookmarks, explainable non-causal holding/watchlist matching (`BR-11`), `consent.revoked.v1` `HOLDING_REF` cleanup (`PF-01`), and `NewsProviderAdapter` (`NEWS-01`–`09`).
- **Services Involved:** `news-service` (`news_db`, 8 tables, Redis `news:*`), `frontend/` (`news/`).
- **Prerequisites:** `M2`, `M3` (`consent.revoked.v1`); **HARD GATE `DEC-15` (`OQ-08`, `OQ-09`)** — live India+US recall verification & written commercial display licensing for Marketaux (or GNews fallback); PO sign-off on `OQ-11`, `OQ-39`, `OQ-40`, `OQ-41`.
- **Exact Deliverables:** `news-service` (`10` public + `3` internal endpoints, Flyway `V001`–`V002`, `NewsProviderAdapter`, `entity_aliases`, `q.news.consent-revoked` consumer); React News Feed, Search, Watchlist & Bookmarks screens.
- **Tests:** `T-NEWS`, `T-SEC-ISO` (watchlist/bookmark IDOR), contract tests asserting mandatory attribution (`AC-09`), zero full-body storage (`A-NMC-02`), and DB-enforced `causal_claim = FALSE` (`AC-10`).
- **Acceptance Criteria:** `AC-09`, `AC-10`, `AC-02`, `PAC-10`.
- **Dependencies:** `M2`, `M3` (optional `M6` for holding symbols — degrades cleanly to watchlist-only).
- **Exit Gates:** Every rendered story displays publisher, UTC timestamp, original `sourceUrl`, and non-causal `matchReason`; portfolio outage never breaks news feed (`BR-16`).
- **Known External Blockers:** 🔴 **`DEC-15` / `OQ-08` / `OQ-09` (News API keys & commercial display license)**.

### M9 — AI CFO MVP (Spring AI + Google Gemini)
- **Scope:** Conversational AI CFO (`AI-01`–`07`, `AI-10`–`16`) with 17 strictly read-only tools, zero-`userId` server-side JWT propagation, deterministic calculations via `analytics-service`/`expense-service`, `<untrusted_data>` prompt-injection framing, `OutputPolicyValidator` (`BR-13`, `AC-15`), persistent conversations, explicitly user-approved financial memory + `ai_user_preferences` (`PF-03`/`DMD-015`), Redis daily quotas, and React AI CFO + Memory Controls UI.
- **Services Involved:** `ai-cfo-service` (`ai_cfo_db`, 10 tables, Redis `ai:quota:*`), `frontend/` (`ai-cfo/`, `settings/memory`).
- **Prerequisites:** `M4`, `M5` (scaffolding + expense/analytics tools can start before `M6`/`M8`); `M6` & `M8` for full cross-domain synthesis; **HARD GATE `GEMINI_API_KEY` (Paid Tier prod — `R-16`, `OQ-13`)**; PO/Legal sign-off on `OQ-42`–`46`, `OQ-48`, `PF-03` (`DMD-015`).
- **Exact Deliverables:** `ai-cfo-service` (`16` public endpoints, `17` read-only `@Tool` beans, Flyway `V001`–`V003`, `UntrustedDataSanitizer`, `OutputPolicyValidator`, `T-AI-EVAL` harness); React AI Chat workspace, citation/fact-calc UI, Memory review/approve/delete UI, and daily quota indicator.
- **Tests:** `T-AI`, `T-AI-EVAL` (live Gemini evaluation passing `OQ-44` thresholds), `T-ARCH` (zero write tools, zero `userId` params, zero cross-DB JDBC), `T-SEC-ISO`, `T-SEC-SECRETS`, `PAC-18` indirect prompt-injection adversarial tests, `T-RES` (Gemini outage `503` leaves expenses `200 OK`).
- **Acceptance Criteria:** `AC-08`, `AC-10`–`AC-17`, `PAC-11`–`PAC-14`, `PAC-17`, `PAC-18`.
- **Dependencies:** `M4`, `M5`, `M6`, `M8` + `GEMINI_API_KEY` + `OQ-46` legal sign-off.
- **Exit Gates:** Live `T-AI-EVAL` meets all PO-approved thresholds (`OQ-44`); zero secret leaks; zero unapproved memory injection; zero directive trade recommendations; Gemini outage isolated (`AC-16`).
- **Known External Blockers:** 🔴 **`GEMINI_API_KEY` (Paid Tier) / `OQ-13`** and 🔴 **`OQ-46` (Indian regulatory financial-advice boundary legal review)**.

### M10 — Cross-Service Data Rights (`IAM-06`), Security Hardening, AWS Deployment & Launch
- **Scope:** End-to-end `IAM-06` personal data export & account deletion saga across all 7 PostgreSQL databases + Redis (`PF-02` symmetrical), AWS Terraform IaC (`infra/aws/`), staging/prod ECS Fargate deployment, performance/load testing, external penetration test, WCAG 2.2 AA audit, RDS encrypted backup restore drill, and legal/compliance sign-off (`A-SEC-26`).
- **Services Involved:** All **8** microservices + `frontend/` + `infra/aws/`.
- **Prerequisites:** `M1`–`M9` complete; PO/Security/Legal sign-off on `OQ-04` (AWS region/residency & budget), `OQ-05` (SLOs & RPO/RTO), `OQ-20`–`22` (export format, deletion grace window, retention schedule), `OQ-52` (privacy-minimized analytics), `OQ-53` (compliance & pen-test), `OQ-55`–`57` (browser/WCAG matrix, Should/Could cutline, out-of-scope confirmation).
- **Exact Deliverables:** `IAM-06` export/deletion handlers across all 6 downstream services + `identity-service` coordinator; Terraform modules under `infra/aws/`; GitHub Actions ECS release pipeline; load-test, pen-test, restore-drill, and WCAG 2.2 AA compliance reports.
- **Tests:** `T-DATA-RIGHTS` (proving complete 7-DB export & deletion + immediate OAuth token destruction), k6/Gatling `PERF`, `T-RES` chaos/fault-injection, external pen-test, RDS restore drill, Playwright + axe-core full browser matrix.
- **Acceptance Criteria:** `PAC-04`, all `AC-01`–`AC-18` regression pass, `A-DOD-01`–`A-DOD-08`.
- **Dependencies:** `M1`–`M9`.
- **Exit Gates:** Zero Critical/High pen-test or SCA findings; RDS restore drill verified within RPO/RTO (`OQ-05`); `A-SEC-26` legal/compliance sign-off obtained; named owners (`OQ-50`) approve production launch.
- **Known External Blockers:** 🔴 **`OQ-04`, `OQ-05`, `OQ-20`–`22`, `OQ-53` (AWS budget/residency, legal retention & compliance review)**.

### M11 — Post-MVP Expansion *(Deferred — Separate Per-Capability Validation Required)*
- **Scope:** Post-MVP `Later` requirements (`EXP-11` regulated automatic bank/transaction aggregation under `A-AGG-01`–`04` & `OQ-16`; `AI-08` periodic monthly reports; `AI-09` explainable anomaly detection), extraction of `notification-service` via RabbitMQ (`ADR-002`), Financial Goals & FIRE projections, financial education modules, native mobile client (`A-TECH-09` reusing `/api/v1/`), and additional portfolio/broker adapters.
- **Prerequisites:** Stable `M10` production operation + dedicated legal/security/consent validation per capability.
- **Exit Gates:** Independent SDD architecture/data/API specification and compliance sign-off before coding each `M11` capability.
