# FinMind — API and Event Requirements Traceability Matrix

| Field | Value |
|---|---|
| SDD Phase | Phase 3 — API and Event Contract Specifications |
| Status | **Proposed — Pending Product-Owner Review** |
| Date | 10 December 2026 |
| Coverage Scope | `68` BRD FRs (`IAM-01`–`07`, `DASH-01`–`08`, `PORT-01`–`09`, `EXP-01`–`12`, `NEWS-01`–`09`, `AI-01`–`16`, `MCP-01`–`07`), `16` Business Rules (`BR-01`–`16`), `18` Acceptance Criteria (`AC-01`–`18`) → `94` Public `/api/v1/` Endpoints (+1 JWKS), `21` Internal `/internal/v1/` Endpoints, `17` Read-Only AI Tools, `11` RabbitMQ Events |
| Companion Specs | [Public API Overview](public-api-overview.md) · [Internal Service APIs](internal-service-apis.md) · [AI Tool Contracts](ai-tool-contracts.md) · [RabbitMQ Event Catalog](rabbitmq-event-catalog.md) · [Master Data Dictionary](../data-models/data-dictionary.md) |

---

## 1. Functional Requirements → API / Event / Tool / Data Model Traceability

### 1.1 Identity, Authentication & Profile (`IAM-01`–`IAM-07`)

| BRD ID | Public API Endpoint(s) | Internal API / Event / Tool | Data Model Entities | BR / AC / ADR / OQ |
|---|---|---|---|---|
| **IAM-01** | `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `POST /api/v1/auth/verify-email` | `audit.event.v1` | `identity_db`: `users`, `user_profiles`, `auth_identities`, `verification_tokens` | `BR-01`, `AC-01`, `ADR-007`, `OQ-15`, `OQ-17`, `OQ-19`, `OQ-23` |
| **IAM-02** | `POST /api/v1/auth/oauth/google`, `POST /api/v1/auth/oauth/google/link` | `audit.event.v1` | `identity_db`: `users`, `auth_identities` | `AC-01`, `ADR-007`, `OQ-18` |
| **IAM-03** | `POST /api/v1/auth/refresh`, `POST /api/v1/auth/logout`, `GET /api/v1/me/sessions`, `DELETE /api/v1/me/sessions`, `DELETE /api/v1/me/sessions/{sessionId}` | `identity.session.revoked.v1` *(conditional)*, `audit.event.v1` | `identity_db`: `refresh_sessions` + Redis `id:rev:<jti>` | `AC-01`, `PAC-01`, `ADR-007`, `OQ-03` |
| **IAM-04** | `GET /api/v1/me/profile`, `PATCH /api/v1/me/profile` | `GET /internal/v1/users/me/preferences`, AI tool `getUserFinancialPreferences` | `identity_db`: `user_profiles` | `BR-01`, `BR-14`, `DEC-12`, `AC-02`, `PAC-02`, `OQ-47` |
| **IAM-05** | `POST /api/v1/auth/verify-email`, `POST /api/v1/auth/verify-email/resend`, `POST /api/v1/auth/password-reset/request`, `POST /api/v1/auth/password-reset/confirm` | `audit.event.v1` | `identity_db`: `verification_tokens`, `auth_identities`, `refresh_sessions` | `PAC-03`, `OQ-15`, `OQ-17` |
| **IAM-06** | `POST /api/v1/me/export-requests`, `GET /api/v1/me/export-requests/{requestId}`, `POST /api/v1/me/deletion-requests` | `identity.user.export-requested.v1`, `identity.user.deletion-requested.v1`, `datarights.service-export.completed.v1`, `datarights.service-deletion.completed.v1`, `audit.event.v1` | `identity_db`: `data_rights_requests`, `data_rights_service_tasks` + all 6 downstream DBs | `PAC-04`, `ADR-004`, `ADR-005`, `OQ-20`, `OQ-21`, `OQ-22` |
| **IAM-07** | `GET /api/v1/consents`, `POST /api/v1/consents`, `GET /api/v1/consents/history`, `DELETE /api/v1/consents/{consentId}`, `GET /api/v1/connections` | `consent.granted.v1`, `consent.revoked.v1`, `audit.event.v1` | `consent_audit_db`: `consent_records`, `consent_history`, `external_connections` | `BR-03`, `AC-02`, `AC-18`, `ADR-008`, `OQ-23`, `OQ-54` |

### 1.2 Financial Overview Dashboard (`DASH-01`–`DASH-08`)

| BRD ID | Public API Endpoint(s) | Internal API / Event / Tool | Data Model Entities | BR / AC / ADR / OQ |
|---|---|---|---|---|
| **DASH-01** | `GET /api/v1/dashboard/overview` | Consumes `expense.transactions.changed.v1`, `portfolio.snapshot.updated.v1`, `consent.revoked.v1` | `analytics_db`: `dashboard_projections` | `BR-05`, `BR-16`, `PAC-05`, `AC-13`, `ADR-005` |
| **DASH-02** | `GET /api/v1/dashboard/overview` (`portfolioWidget`) | `GET /internal/v1/portfolio/summary`, `portfolio.snapshot.updated.v1` | `analytics_db`: `dashboard_projections` · `portfolio_db`: `portfolio_snapshots` | `BR-04`, `AC-06`, `OQ-12`, `OQ-36` |
| **DASH-03** | `GET /api/v1/dashboard/cash-flow` | `GET /internal/v1/expenses/period-summary`, `GET /internal/v1/analytics/calculations/cash-flow` | `analytics_db`: `period_financial_summaries` | `BR-06`, `BR-09`, `AC-05`, `DEC-13`, `OQ-34` |
| **DASH-04** | `GET /api/v1/dashboard/savings` | `GET /internal/v1/analytics/calculations/savings-rate` | `analytics_db`: `period_financial_summaries` (`formula_version`, `excluded_types_json`) | `BR-06`, `BR-09`, `AC-05`, `PAC-06`, `OQ-26` |
| **DASH-05** | `GET /api/v1/dashboard/trends`, `GET /api/v1/dashboard/allocation` | `GET /internal/v1/portfolio/summary`, `GET /internal/v1/expenses/period-summary` | `analytics_db`: `period_financial_summaries`, `net_worth_snapshots` | `BR-04`, `OQ-07` |
| **DASH-06** | Shared `periodYm`/`fromDate`/`toDate`/`reportingCurrency` query contract across all `/api/v1/dashboard/**` endpoints | Consistent propagation to `/internal/v1/expenses/**` & `/internal/v1/analytics/**` | `analytics_db`: `dashboard_projections` | `AC-05`, `OQ-34` |
| **DASH-07** | `GET /api/v1/dashboard/net-worth`, `GET /api/v1/analytics/fx-rates` | `GET /internal/v1/analytics/calculations/net-worth-components` | `analytics_db`: `net_worth_snapshots`, `net_worth_components`, `fx_rate_snapshots` | `BR-05`, `BR-15`, `DMD-011`, `OQ-12`, `OQ-37` |
| **DASH-08** | Standardized `FreshnessMetadata` on every `/api/v1/dashboard/**` response | Propagated from `expense-service` & `portfolio-service` | `analytics_db`: `dashboard_projections` (`expense_as_of`, `portfolio_as_of`) | `BR-04`, `AC-06`, `PAC-05` |

### 1.3 Portfolio Management & INDmoney MCP (`PORT-01`–`PORT-09`, `MCP-01`–`MCP-07` — Gated `DEC-14`)

| BRD ID | Public API Endpoint(s) | Internal API / Event / Tool | Data Model Entities | BR / AC / ADR / OQ |
|---|---|---|---|---|
| **PORT-01** | `POST /api/v1/connections/{provider}/initiate`, `POST /api/v1/connections/{provider}/callback`, `GET /api/v1/connections/{provider}/status`, `GET /api/v1/portfolio/connection-status` | `consent.granted.v1`, `portfolio.sync.requested.v1` | `consent_audit_db`: `external_connections` · `portfolio_db`: `provider_connection_refs` | `BR-03`, `AC-18`, `DEC-14`, `OQ-06` |
| **PORT-02** | `GET /api/v1/portfolio/capabilities`, `POST /api/v1/portfolio/refresh` | `portfolio.sync.requested.v1`, `portfolio.snapshot.updated.v1` | `portfolio_db`: `provider_capabilities`, `portfolio_snapshots` | `BR-04`, `BR-12`, `AC-06`, `OQ-07` |
| **PORT-03** | `GET /api/v1/portfolio/holdings` | `GET /internal/v1/portfolio/holdings`, AI tool `listPortfolioHoldings` | `portfolio_db`: `holding_snapshots`, `instruments` | `AC-06`, `OQ-07` |
| **PORT-04** | `GET /api/v1/portfolio/summary`, `GET /api/v1/portfolio/snapshots` | `GET /internal/v1/portfolio/summary`, `GET /internal/v1/analytics/calculations/portfolio-returns`, AI tools `getPortfolioSummary`, `calculatePortfolioReturns` | `portfolio_db`: `portfolio_snapshots` | `BR-04`, `BR-12`, `AC-06`, `AC-13`, `OQ-36` |
| **PORT-05** | `GET /api/v1/portfolio/allocation` | `GET /internal/v1/analytics/calculations/portfolio-allocation`, AI tool `getPortfolioAllocation` | `portfolio_db`: `asset_classifications` (`UNCLASSIFIED` explicit) | `BR-12`, `OQ-11` |
| **PORT-06** | `GET /api/v1/portfolio/holdings`, `GET /api/v1/portfolio/holdings/{holdingId}` | `GET /internal/v1/portfolio/holdings/{holdingId}` | `portfolio_db`: `holding_snapshots`, `instruments` | `BR-01`, `AC-02` |
| **PORT-07** | `GET /api/v1/market-data/{instrumentId}` | `GET /internal/v1/portfolio/market-data/{instrumentId}`, AI tool `getInstrumentMarketData` | `portfolio_db`: `market_data_points` (`delay_class`) | `BR-04`, `AC-06`, `PAC-07`, `OQ-10` |
| **PORT-08** | `DELETE /api/v1/connections/{provider}`, `DELETE /api/v1/consents/{consentId}` | `POST /internal/v1/connections/{provider}/revoke`, `consent.revoked.v1` | `consent_audit_db`: `encrypted_token_secrets` (hard-deleted) · `portfolio_db`: `provider_connection_refs` | `BR-03`, `AC-07`, `AC-18`, `OQ-38` |
| **PORT-09** | **Negative Guardrail** *(zero trade/order/write endpoints by design)* | Enforced via `ReadOnlyScope` (`portfolio:read`, `market:read`), `provider_capabilities` check, and 17 read-only AI tools | `portfolio_db`: `provider_capabilities (is_read_only_verified = TRUE)` | `BR-02`, `AC-08`, `ADR-010`, `DMD-010` |
| **MCP-01** | `GET /api/v1/portfolio/capabilities` | Startup `tools/list` discovery in `PortfolioProviderAdapter` | `portfolio_db`: `provider_capabilities` | `PAC-15`, `DEC-14`, `OQ-07` |
| **MCP-02** | `POST /api/v1/connections/{provider}/initiate`, `/callback` | `POST /internal/v1/connections/{provider}/access-token` | `consent_audit_db`: `encrypted_token_secrets` (KMS) | `AC-15`, `AC-18`, `ADR-008`, `OQ-06` |
| **MCP-03** | `POST /api/v1/consents` (`ReadOnlyScope` enum rejects `insights:write`) | `POST /internal/v1/connections/{provider}/access-token` | `consent_audit_db`: `consent_records` (`CHECK NOT insights:write`) | `BR-02`, `AC-02`, `AC-08` |
| **MCP-04** | `GET /api/v1/portfolio/summary`, `/holdings`, `/holdings/{id}`, `/market-data/{id}` | `portfolio.snapshot.updated.v1` | `portfolio_db`: `instruments`, `portfolio_snapshots`, `holding_snapshots`, `market_data_points` | `BR-04`, `AC-06`, `A-DQ-01` |
| **MCP-05** | `POST /api/v1/portfolio/refresh` (`202` async) + stale/retryable `429`/`503` contracts | `portfolio.sync.requested.v1` + Resilience4j policies (`ADR-013`) | `portfolio_db` + Redis `port:stale:*`, `port:sync:lock:*`, `port:rl:*` | `BR-16`, `PAC-16`, `AC-16`, `OQ-06` |
| **MCP-06** | `GET /api/v1/connections/{provider}/status`, `GET /api/v1/portfolio/connection-status` | `consent.granted.v1`, `consent.revoked.v1` | `consent_audit_db`: `external_connections` · `portfolio_db`: `provider_connection_refs` | `AC-06`, `OQ-35` |
| **MCP-07** | `DELETE /api/v1/connections/{provider}` | `POST /internal/v1/connections/{provider}/revoke`, `consent.revoked.v1` | `consent_audit_db`: `encrypted_token_secrets`, `consent_history` | `BR-03`, `AC-07`, `OQ-38` |

### 1.4 Expense & Income Management (`EXP-01`–`EXP-12`)

| BRD ID | Public API Endpoint(s) | Internal API / Event / Tool | Data Model Entities | BR / AC / ADR / OQ |
|---|---|---|---|---|
| **EXP-01** | `POST /api/v1/transactions` | `expense.transactions.changed.v1`, `audit.event.v1` | `expense_db`: `transactions` | `DEC-12`, `DEC-13`, `BR-01`, `AC-03`, `OQ-25`, `OQ-28` |
| **EXP-02** | `GET /api/v1/transactions/{transactionId}`, `PATCH /api/v1/transactions/{transactionId}`, `DELETE /api/v1/transactions/{transactionId}` | `expense.transactions.changed.v1`, `audit.event.v1` | `expense_db`: `transactions` (`version`, `deleted_at`) | `BR-01`, `AC-02`, `AC-03`, `DMD-005`, `OQ-22` |
| **EXP-03** | `GET/POST /api/v1/categories`, `PATCH/DELETE /api/v1/categories/{categoryId}` | `audit.event.v1` | `expense_db`: `categories` | `AC-03`, `OQ-27` |
| **EXP-04** | `POST/GET /api/v1/imports`, `GET /api/v1/imports/{importId}`, `PUT /api/v1/imports/{importId}/mapping`, `GET /api/v1/imports/{importId}/preview`, `POST /api/v1/imports/{importId}/commit`, `GET /api/v1/imports/{importId}/rejections` | `expense.transactions.changed.v1`, `audit.event.v1` | `expense_db`: `import_batches`, `import_staged_rows`, `import_validation_errors`, `transactions` | `BR-07`, `BR-08`, `AC-04`, `DMD-009`, `OQ-29`, `OQ-30` |
| **EXP-05** | Same `/api/v1/imports/**` pipeline (`fileFormat: XLSX`, `sheetName`) | Same | `expense_db`: `import_batches` (`file_format`, `sheet_name`) | `BR-07`, `OQ-32` |
| **EXP-06** | `PUT /api/v1/imports/{importId}/mapping`, `GET /api/v1/imports/{importId}/preview`, `POST /api/v1/imports/{importId}/commit` (`duplicateResolutions[]`) | — | `expense_db`: `duplicate_match_rules`, `import_staged_rows`, `transactions.dedup_fingerprint` | `BR-08`, `AC-04`, `OQ-31` |
| **EXP-07** | `GET /api/v1/transactions` (filters, search, keyset cursor) | `GET /internal/v1/expenses/transactions`, AI tool `listRecentTransactions` | `expense_db`: `transactions` | `BR-01`, `PAC-08`, `DMD-014` |
| **EXP-08** | `GET /api/v1/expenses/summary` | `GET /internal/v1/expenses/period-summary`, AI tool `getExpensePeriodSummary` | `expense_db`: `transactions` | `BR-06`, `BR-09`, `AC-05`, `OQ-28`, `OQ-34` |
| **EXP-09** | `GET/POST /api/v1/budgets`, `PATCH/DELETE /api/v1/budgets/{budgetId}`, `GET /api/v1/budgets/status` | `GET /internal/v1/expenses/budget-status`, AI tool `getMonthlyBudgetStatus` | `expense_db`: `budgets` | `BR-06`, `ADR-002`, `OQ-33` |
| **EXP-10** | `GET /api/v1/expenses/breakdown`, `GET /api/v1/analytics/spending-comparison` | `GET /internal/v1/expenses/category-breakdown`, `GET /internal/v1/analytics/calculations/period-comparison`, AI tools `getExpenseCategoryBreakdown`, `compareSpendingPeriods` | `expense_db`: `transactions` · `analytics_db`: `period_financial_summaries` | `BR-06`, `BR-09`, `PAC-09`, `OQ-34` |
| **EXP-11** | **Deferred (`Later` / Post-MVP `M11`)** — No MVP endpoint | Reserved `source_type = 'AUTO_AGGREGATOR'` & `external_source_ref` | `expense_db`: `transactions` | `OQ-16` |
| **EXP-12** | `GET /api/v1/transactions/export` | `audit.event.v1` | `expense_db`: `transactions` | `BR-01`, `OQ-20` |

### 1.5 Financial News & Market Intelligence (`NEWS-01`–`NEWS-09` — Gated `DEC-15`)

| BRD ID | Public API Endpoint(s) | Internal API / Event / Tool | Data Model Entities | BR / AC / ADR / OQ |
|---|---|---|---|---|
| **NEWS-01** | `GET /api/v1/news` | `NewsProviderAdapter` (gated `DEC-15`) | `news_db`: `news_articles` + Redis `news:feed:*` | `PAC-10`, `DEC-15`, `OQ-08` |
| **NEWS-02** | `GET /api/v1/news`, `GET /api/v1/news/{articleId}` | `GET /internal/v1/news/articles/{articleId}` | `news_db`: `news_articles` (mandatory attribution, zero full body) | `AC-09`, `DMD-012`, `OQ-09` |
| **NEWS-03** | `GET /api/v1/news/search` | `GET /internal/v1/news/search`, AI tool `searchFinancialNews` | `news_db`: `news_articles`, `article_entities`, `entity_aliases` | `A-NMC-04`, `OQ-11` |
| **NEWS-04** | `GET/POST /api/v1/watchlist`, `DELETE /api/v1/watchlist/{watchlistItemId}` | `audit.event.v1` | `news_db`: `watchlists` | `BR-01`, `AC-02`, `OQ-39` |
| **NEWS-05** | `GET /api/v1/news/relevant` | `GET /internal/v1/portfolio/symbols`, `GET /internal/v1/news/relevant`, `consent.revoked.v1` (`PF-01`), AI tool `getRelevantPortfolioNews` | `news_db`: `article_relevance_matches` (`causal_claim = FALSE`) | `BR-11`, `AC-10`, `DMD-012`, `OQ-40` |
| **NEWS-06** | Shared `region`, `market`, `topic`, `from`, `to` filters on `/api/v1/news` & `/api/v1/news/search` | Shared query contract on `/internal/v1/news/search` | `news_db`: `news_articles`, `article_entities` | — |
| **NEWS-07** | `publishedAt`, `eventAt`, `recencyLabel` on all `NewsArticleDto` responses | Same | `news_db`: `news_articles` | `BR-14`, `AC-09`, `OQ-41` |
| **NEWS-08** | `GET /api/v1/news?deduplicateClusters=true` + `clusterKey` | — | `news_db`: `news_articles.cluster_key` | — |
| **NEWS-09** | `GET/POST /api/v1/news/bookmarks`, `DELETE /api/v1/news/bookmarks/{articleId}` | — | `news_db`: `article_bookmarks` | `BR-01`, `AC-02` |

### 1.6 AI CFO (`AI-01`–`AI-16`)

| BRD ID | Public API Endpoint(s) | Internal API / Event / Tool | Data Model Entities | BR / AC / ADR / OQ |
|---|---|---|---|---|
| **AI-01** | `POST /api/v1/ai/conversations`, `POST /api/v1/ai/conversations/{conversationId}/messages` | Server-side JWT propagation; `audit.event.v1` | `ai_cfo_db`: `conversations`, `chat_messages` | `BR-01`, `AC-11`, `ADR-009`, `OQ-48` |
| **AI-02** | `POST /api/v1/ai/conversations/{conversationId}/messages` | All 17 read-only tools + standard `UNAVAILABLE` envelope | `ai_cfo_db`: `chat_messages`, `ai_tool_executions` | `BR-12`, `AC-11`, `AC-13` |
| **AI-03** | `POST /api/v1/ai/conversations/{conversationId}/messages` | AI tools: `getPortfolioSummary`, `listPortfolioHoldings`, `getInstrumentMarketData`, `getPortfolioAllocation`, `calculatePortfolioReturns` | `portfolio_db`, `analytics_db` (via REST ONLY) | `BR-02`, `AC-11` |
| **AI-04** | `POST /api/v1/ai/conversations/{conversationId}/messages` | AI tools: `getExpensePeriodSummary`, `getExpenseCategoryBreakdown`, `listRecentTransactions`, `getMonthlyBudgetStatus`, `compareSpendingPeriods` | `expense_db`, `analytics_db` (via REST ONLY) | `BR-06`, `AC-11` |
| **AI-05** | `POST /api/v1/ai/conversations/{conversationId}/messages` | AI tools: `searchFinancialNews`, `getRelevantPortfolioNews` | `news_db` (via REST ONLY) | `BR-11`, `AC-10`, `AC-12` |
| **AI-06** | `POST /api/v1/ai/conversations/{conversationId}/messages` | Multi-tool bounded orchestration (max 5 calls/turn) | `ai_cfo_db`: `chat_messages`, `ai_tool_executions` | `PAC-11`, `AC-11`, `AC-12` |
| **AI-07** | `GET/PATCH/DELETE /api/v1/ai/conversations[/{id}]`, `GET /messages`, `GET/POST /api/v1/ai/memory`, `POST /memory/{id}/approve`, `PATCH/DELETE /memory/{id}`, `GET/PATCH /memory/settings` | AI tool `getApprovedFinancialMemory`; `identity.user.deletion-requested.v1` | `ai_cfo_db`: `conversations`, `chat_messages`, `financial_memories`, `memory_consent_logs` | `BR-01`, `AC-02`, `AC-14`, `PAC-17`, `DMD-013`, `OQ-42`, `OQ-43` |
| **AI-08** | **Deferred (`Later` / Post-MVP `M11`)** — No MVP endpoint | — | — | Periodic monthly report generation |
| **AI-09** | **Deferred (`Later` / Post-MVP `M11`)** — No MVP endpoint | — | — | Explainable anomaly detection |
| **AI-10** | `POST /api/v1/ai/conversations/{conversationId}/messages` (`adviceDisclaimer`) | Prompt policy + `OutputPolicyValidator` | `ai_cfo_db`: `chat_messages`, `ai_safety_audits` | `BR-13`, `OQ-46` |
| **AI-11** | `POST /api/v1/ai/conversations/{conversationId}/messages` | 6 `/internal/v1/analytics/calculations/**` endpoints + tools | `analytics_db`: `calculation_runs` | `BR-09`, `AC-17`, `ADR-010`, `OQ-49` |
| **AI-12** | `POST /api/v1/ai/conversations/{conversationId}/messages` | `OutputPolicyValidator` blocking directive buy/sell advice | `ai_cfo_db`: `ai_safety_audits` | `BR-13`, `AC-08`, `PAC-12`, `OQ-46` |
| **AI-13** | `POST /api/v1/ai/conversations/{conversationId}/messages` (`role: "CLARIFICATION"`) | Prompt clarification contract | `ai_cfo_db`: `chat_messages` (`role = 'CLARIFICATION'`) | `PAC-13` |
| **AI-14** | `POST /api/v1/ai/conversations/{conversationId}/messages` (`citations[]`, `freshnessMetadata[]`, `factCalcLabels`, `caveats[]`) | Structured `FinancialAnswer` contract | `ai_cfo_db`: `chat_messages` | `BR-10`, `AC-12` |
| **AI-15** | `POST /api/v1/ai/conversations/{conversationId}/messages` (`isPartial`, `failedSources[]`) | Standard tool failure envelope | `ai_cfo_db`: `chat_messages`, `ai_tool_executions` | `BR-12`, `BR-16`, `AC-13` |
| **AI-16** | `GET /api/v1/ai/usage`, `POST /api/v1/ai/conversations/{conversationId}/messages` | 17-tool static read-only allowlist, max 5 calls/turn, timeouts, Redis `ai:quota:*` | `ai_cfo_db`: `ai_tool_executions`, `model_usage_records`, `ai_safety_audits` | `BR-02`, `PAC-14`, `AC-08`, `OQ-45` |

---

## 2. Business Rules (`BR-01`–`BR-16`) & Acceptance Criteria (`AC-01`–`AC-18`) Contract Enforcement

| BRD Rule / AC | Contract Enforcement Point(s) |
|---|---|
| `BR-01` / `AC-02` | `BearerAuth` JWT `sub` everywhere; zero `userId` in request bodies or AI tool schemas; `api-gateway` strips `X-User-Id`; `404 RESOURCE_NOT_FOUND` anti-IDOR masking. |
| `BR-02` / `AC-08` | Zero investment write/trade endpoints; `ReadOnlyScope` enum rejects `insights:write` (`403 SCOPE_VIOLATION_WRITE_FORBIDDEN`); 17 strictly read-only AI tools. |
| `BR-03` / `AC-07`, `AC-18` | `POST /consents` mandatory before `/connections/{provider}/initiate`; `DELETE /consents/{id}` & `/connections/{provider}` purge tokens & emit `consent.revoked.v1`. |
| `BR-04` / `AC-06` | `FreshnessMetadata`, `valuationAt`, `retrievedAt`, `delayClass`, `providerInstrumentId` mandatory across `portfolio-api` & `analytics-api`. |
| `BR-05` / `AC-13` | `completenessStatus: "PARTIAL"`, `missingCategories[]`, `DataAvailabilityStatus: "UNAVAILABLE"`, nullable monetary strings (never `"0.0000"`). |
| `BR-06` / `AC-05` | Summaries and analytics read strictly committed `transactions` by `LocalDate` `transactionDate` (`EXP-08`, `DASH-03/04`). |
| `BR-07`, `BR-08` / `AC-04` | Isolated `/imports/{id}/mapping` → `/preview` → `/commit` (`Idempotency-Key` + `duplicateResolutions[]` required; `422 UNRESOLVABLE_DUPLICATES`). |
| `BR-09` / `AC-17` | 6 `/internal/v1/analytics/calculations/**` endpoints + `expense-service` deterministic endpoints returning `BigDecimal` strings + `calculationRunId`. |
| `BR-10`, `BR-11`, `BR-12`, `BR-13` / `AC-10`–`12` | `factCalcLabels`, `causalClaim: false` (`const: false`), `matchReason`, nullable unavailable values, `adviceDisclaimer`, `OutputPolicyValidator`. |
| `BR-14`, `BR-15` | UTC ISO-8601 `date-time`, `YYYY-MM-DD` `date`, ISO-4217 `CurrencyCode` (`INR` default), exact decimal strings, `FxConversionMetadata` (`FX_UNAVAILABLE_PER_CURRENCY_ONLY` until `OQ-12`). |
| `BR-16` / `AC-16` | `expense-service` has zero sync dependencies; degraded `200 OK` with `isPartial: true` & `failedSources[]`; `503 AI_SERVICE_UNAVAILABLE` isolated to `/api/v1/ai/**`. |
| `AC-01`, `AC-14`, `AC-15` | Full `identity-api` auth/OIDC/logout flows; full `ai-cfo-api` conversation/memory inspect/edit/delete/approve controls; zero secrets/tokens in responses, errors, or events. |

---

## 3. Requirements Explicitly Without an MVP API or Event Contract

| BRD ID | Priority / Type | Why No MVP API or Event Contract Exists |
|---|---|---|
| **`EXP-11`** | `Later` (Post-MVP `M11`) | Automatic bank/transaction aggregation is explicitly out of MVP scope (`OQ-16`). Data model reserves `source_type = 'AUTO_AGGREGATOR'` and `external_source_ref` as an extension hook only. |
| **`AI-08`** | `Later` (Post-MVP `M11`) | Scheduled periodic monthly financial report generation is explicitly post-MVP. |
| **`AI-09`** | `Later` (Post-MVP `M11`) | Automated unusual spending anomaly detection is explicitly post-MVP. |
| **`PORT-09`** | `Must` (Negative Guardrail) | Satisfied by the deliberate **absence** of any trade/order/execution endpoint or AI tool, enforced via static architecture tests (`T-ARCH`) and schema allowlists (`AC-08`). |
| **`A-SEC-26`** | Governance Gate | Pre-launch Indian legal/privacy/regulatory compliance sign-off (`OQ-53`) — non-API organizational release gate. |
| **`A-NFR-07`, `A-UX-01`–`08`** | Frontend / UX | WCAG 2.2 AA accessibility and responsive UI layout belong to the React SPA (`frontend/`) consuming these APIs. |
