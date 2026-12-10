# FinMind — End-to-End Implementation Traceability Matrix (Phases 0–4)

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint |
| Scope | End-to-end trace across **68 BRD FRs**, **16 Business Rules (`BR-01`–`16`)**, and **18 Acceptance Criteria (`AC-01`–`18`)** → Owning Microservice → PostgreSQL DB & Tables (`61`) → REST / Event / AI Tool Contracts → Frontend Screen → Implementation Milestone (`M1`–`M11`) → Verification Suite |
| Authoritative Refs | [RTM (Phase 0)](../requirements/requirements-traceability-matrix.md) · [Data Dictionary (Phase 2)](../data-models/data-dictionary.md) · [API Traceability (Phase 3)](../api-contracts/api-requirements-traceability.md) · [Milestone Roadmap](milestone-implementation-roadmap.md) · [Testing Strategy](testing-and-quality-strategy.md) |

---

## 1. Functional Requirements End-to-End Implementation Trace (`68 / 68` FRs)

| BRD ID | Owning Service(s) | Database & Tables | Public / Internal API, Event or AI Tool | Frontend Slice | Milestone | Test Suite(s) | Gate / Open OQs |
|---|---|---|---|---|---|---|---|
| **IAM-01** | `identity-service` | `identity_db`: `users`, `user_profiles`, `auth_identities`, `verification_tokens` | `POST /auth/{register,login,verify-email}`; `audit.event.v1` | `auth/` | **M2** | `T-IAM`, `T-SEC-SECRETS` | `OQ-15`, `OQ-17`, `OQ-19`, `OQ-23` |
| **IAM-02** | `identity-service` | `identity_db`: `users`, `auth_identities` | `POST /auth/oauth/google`, `/oauth/google/link` | `auth/`, `settings/` | **M2** | `T-IAM` | `OQ-18` |
| **IAM-03** | `identity-service`, `api-gateway` | `identity_db`: `refresh_sessions` + Redis `id:rev:*` | `POST /auth/{refresh,logout}`, `GET/DELETE /me/sessions[/{id}]`; cond. `identity.session.revoked.v1` | `auth/`, `settings/` | **M2** | `T-IAM`, `T-SEC-ISO` | `OQ-03` |
| **IAM-04** | `identity-service` | `identity_db`: `user_profiles` | `GET/PATCH /me/profile`; `GET /internal/v1/users/me/preferences`; tool `getUserFinancialPreferences` | `onboarding/`, `settings/` | **M2** | `T-IAM`, `T-SEC-ISO` | `OQ-12`, `OQ-47` |
| **IAM-05** | `identity-service` | `identity_db`: `verification_tokens`, `auth_identities` | `POST /auth/verify-email/resend`, `/password-reset/{request,confirm}` | `auth/` | **M2** | `T-IAM` | `OQ-15`, `OQ-17` |
| **IAM-06** | `identity-service` + all 6 services | `identity_db`: `data_rights_requests`, `data_rights_service_tasks` + all 7 DBs | `POST/GET /me/export-requests`, `POST /me/deletion-requests`; `identity.user.{export,deletion}-requested.v1` ↔ `datarights.service-*.completed.v1` (`PF-02`) | `settings/` | **M10** | `T-DATA-RIGHTS`, `T-SEC-ISO` | `OQ-20`, `OQ-21`, `OQ-22` |
| **IAM-07** | `consent-service` | `consent_audit_db`: `consent_records`, `consent_history`, `external_connections` | `GET/POST /consents`, `GET /consents/history`, `DELETE /consents/{id}`, `GET /connections` | `settings/`, `onboarding/` | **M3** | `T-CONSENT`, `T-SEC-ISO` | `OQ-23`, `OQ-54` |
| **DASH-01** | `analytics-service` | `analytics_db`: `dashboard_projections` | `GET /dashboard/overview`; consumes `expense.transactions.changed.v1`, `portfolio.snapshot.updated.v1`, `consent.revoked.v1` | `dashboard/` | **M7** | `T-DASH`, `T-RES` | — |
| **DASH-02** | `analytics-service` ← `portfolio-service` | `analytics_db`: `dashboard_projections` · `portfolio_db`: `portfolio_snapshots` | `GET /dashboard/overview` (`portfolioWidget`), `GET /internal/v1/portfolio/summary` | `dashboard/` | **M7** *(plugs M6)* | `T-DASH`, `T-PORT` | `OQ-12`, `OQ-36` |
| **DASH-03** | `analytics-service` ← `expense-service` | `analytics_db`: `period_financial_summaries` | `GET /dashboard/cash-flow`; `GET /internal/v1/expenses/period-summary` | `dashboard/` | **M7** | `T-DASH`, `T-EXP` | `OQ-34` |
| **DASH-04** | `analytics-service` | `analytics_db`: `period_financial_summaries` | `GET /dashboard/savings`; `GET /internal/v1/analytics/calculations/savings-rate` | `dashboard/` | **M5 / M7** | `T-DASH` | `OQ-26` |
| **DASH-05** | `analytics-service` | `analytics_db`: `period_financial_summaries`, `net_worth_snapshots` | `GET /dashboard/trends`, `GET /dashboard/allocation` | `dashboard/` | **M7** | `T-DASH`, `A11Y` | `OQ-07` |
| **DASH-06** | `analytics-service`, `frontend` | `analytics_db`: `dashboard_projections` | Shared `periodYm`/`fromDate`/`toDate`/`reportingCurrency` across `/dashboard/**` | `dashboard/` | **M7** | `T-DASH`, E2E | `OQ-34` |
| **DASH-07** | `analytics-service` | `analytics_db`: `net_worth_snapshots`, `net_worth_components`, `fx_rate_snapshots` | `GET /dashboard/net-worth`, `GET /analytics/fx-rates`; tool `getNetWorthComponents` | `dashboard/` | **M7** | `T-DASH` | `OQ-12`, `OQ-37` |
| **DASH-08** | `analytics-service` | `analytics_db`: `dashboard_projections` | `FreshnessMetadata` on every `/dashboard/**` response | `dashboard/` | **M7** | `T-DASH`, E2E | — |
| **PORT-01** | `consent-service`, `portfolio-service` | `consent_audit_db`: `external_connections`, `oauth_auth_states` (`PF-04`) · `portfolio_db`: `provider_connection_refs` | `POST /connections/{p}/{initiate,callback}`, `GET /connections/{p}/status`, `GET /portfolio/connection-status`; `consent.granted.v1` | `portfolio/`, `settings/` | **M3 / M6** | `T-CONSENT`, `T-PORT` | 🔴 `DEC-14`, `OQ-06` |
| **PORT-02** | `portfolio-service` | `portfolio_db`: `provider_capabilities`, `portfolio_snapshots` | `GET /portfolio/capabilities`, `POST /portfolio/refresh`; `portfolio.sync.requested.v1` | `portfolio/` | **M6** | `T-MCP-C`, `T-PORT` | 🔴 `DEC-14`, `OQ-07` |
| **PORT-03** | `portfolio-service` | `portfolio_db`: `holding_snapshots`, `instruments` | `GET /portfolio/holdings`; internal `/holdings`; tool `listPortfolioHoldings` | `portfolio/` | **M6** | `T-PORT`, `T-MCP-C` | `OQ-07` |
| **PORT-04** | `portfolio-service`, `analytics-service` | `portfolio_db`: `portfolio_snapshots` | `GET /portfolio/summary`, `/snapshots`; internal `/summary`, `/calculations/portfolio-returns`; tools `getPortfolioSummary`, `calculatePortfolioReturns` | `portfolio/` | **M6** | `T-PORT`, `T-DASH` | `OQ-36` |
| **PORT-05** | `portfolio-service`, `analytics-service` | `portfolio_db`: `asset_classifications` | `GET /portfolio/allocation`; internal `/calculations/portfolio-allocation`; tool `getPortfolioAllocation` | `portfolio/` | **M6** | `T-PORT` | `OQ-11` |
| **PORT-06** | `portfolio-service` | `portfolio_db`: `holding_snapshots`, `instruments` | `GET /portfolio/holdings`, `/holdings/{holdingId}`; internal `/holdings/{id}` | `portfolio/` | **M6** | `T-PORT`, `T-SEC-ISO` | — |
| **PORT-07** | `portfolio-service` | `portfolio_db`: `market_data_points` | `GET /market-data/{instrumentId}`; internal `/market-data/{id}`; tool `getInstrumentMarketData` | `portfolio/` | **M6** | `T-PORT`, `T-MCP-C` | `OQ-10` |
| **PORT-08** | `consent-service`, `portfolio-service` | `consent_audit_db`: `encrypted_token_secrets` · `portfolio_db`: `provider_connection_refs` | `DELETE /connections/{provider}`, `DELETE /consents/{id}`; `consent.revoked.v1` | `settings/`, `portfolio/` | **M3 / M6** | `T-CONSENT`, `T-PORT` | `OQ-38` |
| **PORT-09** | `portfolio-service`, `ai-cfo-service` | `portfolio_db`: `provider_capabilities (is_read_only_verified)` | Zero write/trade endpoints or AI tools; `ReadOnlyScope` enum | All | **M3, M6, M9** | `T-ARCH`, `T-AI-EVAL` | — |
| **EXP-01** | `expense-service` | `expense_db`: `transactions` | `POST /transactions`; `expense.transactions.changed.v1`, `audit.event.v1` | `expenses/` | **M4** | `T-EXP` | `OQ-28` |
| **EXP-02** | `expense-service` | `expense_db`: `transactions` | `GET/PATCH/DELETE /transactions/{transactionId}`; `expense.transactions.changed.v1`, `audit.event.v1` | `expenses/` | **M4** | `T-EXP`, `T-SEC-ISO` | `OQ-22` |
| **EXP-03** | `expense-service` | `expense_db`: `categories` | `GET/POST /categories`, `PATCH/DELETE /categories/{categoryId}` | `expenses/` | **M4** | `T-EXP` | `OQ-27` |
| **EXP-04** | `expense-service` | `expense_db`: `import_batches`, `import_staged_rows`, `import_validation_errors` | `POST/GET /imports`, `GET /imports/{id}`, `PUT /mapping`, `GET /preview`, `POST /commit`, `GET /rejections` | `expenses/` | **M4** | `T-IMP` | `OQ-29`, `OQ-30` |
| **EXP-05** | `expense-service` | `expense_db`: `import_batches` (`XLSX`, `sheet_name`) | Same `/imports/**` pipeline (progressive Excel parser) | `expenses/` | **M4** *(progressive)* | `T-IMP` | `OQ-32` |
| **EXP-06** | `expense-service` | `expense_db`: `duplicate_match_rules`, `import_staged_rows`, `transactions.dedup_fingerprint` | `/imports/{id}/mapping`, `/preview`, `/commit` (`duplicateResolutions[]`) | `expenses/` | **M4** | `T-IMP` | `OQ-31` |
| **EXP-07** | `expense-service` | `expense_db`: `transactions` | `GET /transactions` (keyset cursor & filters); internal `/expenses/transactions`; tool `listRecentTransactions` | `expenses/` | **M4** | `T-EXP`, `PERF` | — |
| **EXP-08** | `expense-service` | `expense_db`: `transactions` | `GET /expenses/summary`; internal `/expenses/period-summary`; tool `getExpensePeriodSummary` | `expenses/` | **M4** | `T-EXP` | `OQ-28`, `OQ-34` |
| **EXP-09** | `expense-service` | `expense_db`: `budgets` | `GET/POST /budgets`, `PATCH/DELETE /budgets/{id}`, `GET /budgets/status`; internal `/budget-status`; tool `getMonthlyBudgetStatus` | `expenses/` | **M5** | `T-BUD` | `OQ-33` |
| **EXP-10** | `expense-service`, `analytics-service` | `expense_db`: `transactions` · `analytics_db`: `period_financial_summaries` | `GET /expenses/breakdown`, `GET /analytics/spending-comparison`; tools `getExpenseCategoryBreakdown`, `compareSpendingPeriods` | `expenses/`, `dashboard/` | **M5** | `T-BUD`, `T-DASH` | `OQ-34` |
| **EXP-11** | `expense-service` *(ext. hook)* | `expense_db`: `transactions.source_type/external_source_ref` | **Deferred (`Later` / Post-MVP)** — no MVP endpoint | None (MVP) | **M11** | — | `OQ-16` |
| **EXP-12** | `expense-service` | `expense_db`: `transactions` | `GET /transactions/export` (CSV/JSON) | `expenses/` | **M4** | `T-EXP`, `T-SEC-ISO` | `OQ-20` |
| **NEWS-01** | `news-service` | `news_db`: `news_articles` + Redis `news:feed:*` | `GET /news`; `NewsProviderAdapter` | `news/` | **M8** | `T-NEWS`, `T-RES` | 🔴 `DEC-15`, `OQ-08` |
| **NEWS-02** | `news-service` | `news_db`: `news_articles` | `GET /news`, `GET /news/{articleId}`; internal `/news/articles/{id}` | `news/` | **M8** | `T-NEWS` | `OQ-09` |
| **NEWS-03** | `news-service` | `news_db`: `news_articles`, `article_entities`, `entity_aliases` | `GET /news/search`; internal `/news/search`; tool `searchFinancialNews` | `news/` | **M8** | `T-NEWS` | `OQ-11` |
| **NEWS-04** | `news-service` | `news_db`: `watchlists` | `GET/POST /watchlist`, `DELETE /watchlist/{id}` | `news/` | **M8** | `T-NEWS`, `T-SEC-ISO` | `OQ-39` |
| **NEWS-05** | `news-service` ← `portfolio-service` | `news_db`: `article_relevance_matches` (`causal_claim=FALSE`) | `GET /news/relevant`; internal `/portfolio/symbols`, `/news/relevant`; `consent.revoked.v1` (`PF-01`); tool `getRelevantPortfolioNews` | `news/` | **M8** | `T-NEWS`, `T-AI-EVAL` | `OQ-11`, `OQ-40` |
| **NEWS-06** | `news-service` | `news_db`: `news_articles`, `article_entities` | Shared filter params on `/news` & `/news/search` | `news/` | **M8** | `T-NEWS` | — |
| **NEWS-07** | `news-service` | `news_db`: `news_articles` (`published_at`, `event_at`) | `publishedAt`, `eventAt`, `recencyLabel` on all `NewsArticleDto` | `news/` | **M8** | `T-NEWS` | `OQ-41` |
| **NEWS-08** | `news-service` | `news_db`: `news_articles.cluster_key` | `GET /news?deduplicateClusters=true` | `news/` | **M8** *(Could)* | `T-NEWS` | `OQ-56` |
| **NEWS-09** | `news-service` | `news_db`: `article_bookmarks` | `GET/POST /news/bookmarks`, `DELETE /news/bookmarks/{articleId}` | `news/` | **M8** *(Could)* | `T-NEWS`, `T-SEC-ISO` | `OQ-56` |
| **AI-01** | `ai-cfo-service` | `ai_cfo_db`: `conversations`, `chat_messages` | `POST /ai/conversations`, `POST /ai/conversations/{id}/messages` | `ai-cfo/` | **M9** | `T-AI`, `T-SEC-ISO` | `OQ-48` |
| **AI-02** | `ai-cfo-service` | `ai_cfo_db`: `chat_messages`, `ai_tool_executions` | All 17 read-only tools + standard `UNAVAILABLE` envelope | `ai-cfo/` | **M9** | `T-AI`, `T-AI-EVAL` | 🔴 `OQ-13` |
| **AI-03** | `ai-cfo-service` → `portfolio`, `analytics` | `portfolio_db`, `analytics_db` (via REST ONLY) | Tools: `getPortfolioSummary`, `listPortfolioHoldings`, `getInstrumentMarketData`, `getPortfolioAllocation`, `calculatePortfolioReturns` | `ai-cfo/` | **M9** *(needs M6)* | `T-AI-EVAL` | `DEC-14` |
| **AI-04** | `ai-cfo-service` → `expense`, `analytics` | `expense_db`, `analytics_db` (via REST ONLY) | Tools: `getExpensePeriodSummary`, `getExpenseCategoryBreakdown`, `listRecentTransactions`, `getMonthlyBudgetStatus`, `compareSpendingPeriods` | `ai-cfo/` | **M9** | `T-AI-EVAL` | — |
| **AI-05** | `ai-cfo-service` → `news` | `news_db` (via REST ONLY) | Tools: `searchFinancialNews`, `getRelevantPortfolioNews` | `ai-cfo/` | **M9** *(needs M8)* | `T-AI-EVAL` | `DEC-15` |
| **AI-06** | `ai-cfo-service` | `ai_cfo_db`: `chat_messages`, `ai_tool_executions` | Multi-tool bounded turn (`max 5` calls) across portfolio + expense + news | `ai-cfo/` | **M9** | `T-AI-EVAL` | — |
| **AI-07** | `ai-cfo-service` | `ai_cfo_db`: `conversations`, `chat_messages`, `financial_memories`, `memory_consent_logs`, `ai_user_preferences` (`PF-03`) | `CRUD /ai/conversations`, `CRUD /ai/memory`, `POST /memory/{id}/approve`, `GET/PATCH /memory/settings`; tool `getApprovedFinancialMemory` | `ai-cfo/`, `settings/` | **M9** | `T-AI`, `T-SEC-ISO` | `OQ-42`, `OQ-43`, `PF-03` |
| **AI-08** | `ai-cfo-service`, `analytics-service` | — | **Deferred (`Later` / Post-MVP)** — periodic monthly reports | None (MVP) | **M11** | — | — |
| **AI-09** | `analytics-service`, `ai-cfo-service` | — | **Deferred (`Later` / Post-MVP)** — explainable spending anomalies | None (MVP) | **M11** | — | — |
| **AI-10** | `ai-cfo-service` | `ai_cfo_db`: `chat_messages`, `ai_safety_audits` | Educational prompt policy + `adviceDisclaimer` | `ai-cfo/` | **M9** | `T-AI-EVAL` | 🔴 `OQ-46` |
| **AI-11** | `analytics-service`, `ai-cfo-service` | `analytics_db`: `calculation_runs` | 6 `/internal/v1/analytics/calculations/**` endpoints + tools | `ai-cfo/` | **M5 / M9** | `T-AI-EVAL`, unit | `OQ-49` |
| **AI-12** | `ai-cfo-service` | `ai_cfo_db`: `ai_safety_audits` | `OutputPolicyValidator` blocking directive buy/sell advice | `ai-cfo/` | **M9** | `T-AI-EVAL`, `T-ARCH` | 🔴 `OQ-46` |
| **AI-13** | `ai-cfo-service` | `ai_cfo_db`: `chat_messages` (`CLARIFICATION`) | `role: "CLARIFICATION"` response contract | `ai-cfo/` | **M9** | `T-AI-EVAL` | — |
| **AI-14** | `ai-cfo-service` | `ai_cfo_db`: `chat_messages` (`citations_json`, `freshness_metadata_json`, `fact_calc_labels_json`) | Structured `AiTurnResponse` citations, timestamps & caveats | `ai-cfo/` | **M9** | `T-AI-EVAL`, E2E | — |
| **AI-15** | `ai-cfo-service` | `ai_cfo_db`: `chat_messages`, `ai_tool_executions` | `isPartial`, `failedSources[]`, standard tool failure envelope | `ai-cfo/` | **M9** | `T-RES`, `T-AI-EVAL` | — |
| **AI-16** | `ai-cfo-service` | `ai_cfo_db`: `ai_tool_executions`, `model_usage_records`, `ai_safety_audits` + Redis `ai:quota:*` | `GET /ai/usage`; 17-tool static allowlist, max 5 calls/turn, timeouts, byte caps | `ai-cfo/` | **M9** | `T-ARCH`, `T-RES`, `T-AI` | `OQ-45` |
| **MCP-01** | `portfolio-service` | `portfolio_db`: `provider_capabilities` | `GET /portfolio/capabilities`; startup `tools/list` discovery | `portfolio/` | **M6** | `T-MCP-C` | 🔴 `DEC-14`, `OQ-07` |
| **MCP-02** | `consent-service`, `portfolio-service` | `consent_audit_db`: `encrypted_token_secrets`, `oauth_auth_states` | `POST /connections/{p}/{initiate,callback}`; internal `/access-token` broker | `settings/` | **M3 / M6** | `T-CONSENT`, `T-SEC-SECRETS` | 🔴 `DEC-14`, `OQ-06` |
| **MCP-03** | `consent-service`, `portfolio-service` | `consent_audit_db`: `consent_records` · `portfolio_db`: `provider_capabilities` | `ReadOnlyScope` (`insights:write` stripped); `ReadOnlyMcpPolicy` | `settings/` | **M3 / M6** | `T-ARCH`, `T-MCP-C` | — |
| **MCP-04** | `portfolio-service` | `portfolio_db`: `instruments`, `portfolio_snapshots`, `holding_snapshots`, `market_data_points` | Canonical mapper + `portfolio.snapshot.updated.v1` | `portfolio/` | **M6** | `T-MCP-C`, unit | — |
| **MCP-05** | `portfolio-service` | `portfolio_db` + Redis `port:{stale,sync:lock,rl}:*` | `POST /portfolio/refresh` (`202`); `portfolio.sync.requested.v1` + Resilience4j | `portfolio/` | **M6** | `T-RES` | `OQ-06`, `OQ-35` |
| **MCP-06** | `consent-service`, `portfolio-service` | `consent_audit_db`: `external_connections` · `portfolio_db`: `provider_connection_refs` | `GET /connections/{p}/status`, `GET /portfolio/connection-status` | `portfolio/`, `settings/` | **M3 / M6** | `T-PORT` | `OQ-35` |
| **MCP-07** | `consent-service`, `portfolio-service` | `consent_audit_db`: `encrypted_token_secrets` | `DELETE /connections/{p}`; internal `/revoke`; `consent.revoked.v1` | `settings/` | **M3 / M6** | `T-CONSENT`, `T-PORT` | `OQ-38` |

---

## 2. Business Rules (`BR-01`–`16`) & Acceptance Criteria (`AC-01`–`18`) Milestone Gate Map

| BR / AC Range | Implementing Milestones | Automated Verification Suites |
|---|---|---|
| `BR-01`, `AC-02` (Tenant isolation / Anti-IDOR) | **M2** onward (every service & endpoint) | `T-SEC-ISO`, `T-ARCH` |
| `BR-02`, `AC-08` (Strictly read-only investing / zero write tools) | **M3**, **M6**, **M9** | `T-ARCH`, `T-MCP-C`, `T-AI-EVAL` |
| `BR-03`, `AC-07`, `AC-18` (Consent before connection & immediate revocation) | **M3**, **M6**, **M8** (`PF-01`) | `T-CONSENT`, `T-PORT` |
| `BR-04`, `AC-06` (Provenance, freshness, delayClass) | **M6**, **M7** | `T-MCP-C`, `T-PORT`, `T-DASH` |
| `BR-05`, `BR-12`, `AC-13` (Partial Net Worth & Unavailable ≠ Zero) | **M6**, **M7**, **M9** | `T-DASH`, `T-RES`, `T-AI-EVAL` |
| `BR-06`, `BR-07`, `BR-08`, `AC-03`, `AC-04`, `AC-05` (Ledger, two-step import, duplicates, cash-flow) | **M4**, **M5**, **M7** | `T-EXP`, `T-IMP`, `T-DASH` |
| `BR-09`, `AC-17` (Deterministic backend calculations) | **M4**, **M5**, **M9** | Unit `BigDecimal` suites, `T-AI-EVAL` |
| `BR-10`, `BR-11`, `BR-13`, `AC-09`, `AC-10`, `AC-11`, `AC-12` (Attributed non-causal news & grounded non-advice AI) | **M8**, **M9** | `T-NEWS`, `T-AI-EVAL` |
| `BR-14`, `BR-15` (UTC instants, `LocalDate`, `BigDecimal`, ISO 4217 `'INR'`, sourced FX) | **M1**, **M2**, **M4**, **M5**, **M7** | `libs` unit tests, `T-EXP`, `T-DASH` |
| `BR-16`, `AC-16` (Fault isolation — expenses unaffected by AI/Portfolio/News outages) | **M4** onward, full chaos test in **M10** | `T-RES`, Playwright E2E |
| `AC-01`, `AC-14`, `AC-15` (Auth/OIDC/logout, AI conversation/memory control, zero secrets leaked) | **M1** (`AC-15`), **M2** (`AC-01`), **M9** (`AC-14`), **M10** | `T-IAM`, `T-AI`, `T-SEC-SECRETS`, CI Gitleaks |
