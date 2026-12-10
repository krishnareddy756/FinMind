# FinMind — Microservice Boundaries Specification

| Field | Value |
|---|---|
| SDD Phase | Phase 1 — System Architecture Specification |
| Status | **Proposed — Pending Product-Owner Architecture Review** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [ADR-001](architecture-decisions.md#adr-001), [ADR-002](architecture-decisions.md#adr-002) |

---

## 1. Candidate Service Evaluation and Consolidation Rationale

Nine candidate services were evaluated against BRD v1.0 requirements, data cohesion, security blast radius, independent scalability, and avoiding distributed-system overhead without clear business value:

| # | Candidate Evaluated | Disposition | Architectural Rationale (`ADR-002`) |
|---|---|---|---|
| 1 | **API Gateway / Edge Service** (`api-gateway`) | **ADOPTED** | Single browser/mobile entry point for routing, CORS, Redis rate limiting, correlation IDs, JWT edge check, and forged-header stripping. |
| 2 | **Identity Service** (`identity-service`) | **ADOPTED** *(absorbs User Profile `IAM-04`)* | Consolidates Authentication, Google OIDC, JWT/JWKS, Session Revocation, **User Profile/Preferences (`IAM-04`)**, and Data Rights (`IAM-06`) orchestration. `User` and `UserProfile` have a 1:1 lifecycle created atomically at registration (`Journey 9.1`); splitting them would create distributed onboarding transactions for tiny low-churn metadata with zero scaling benefit. |
| 3 | **User Profile and Consent Service** → refined to **Consent Service** (`consent-service`) | **ADOPTED (Focused Scope)** | Owns **Consent Records (`IAM-07`, `BR-03`)**, **External Connection metadata**, the **KMS-encrypted OAuth Token Vault (`A-SEC-09`)**, and the centralized **immutable redacted `AuditEvent` store (`A-MCS-07`)**. Isolates sensitive third-party OAuth tokens and compliance audit logs from login credentials (`identity-service`) and domain services. |
| 4 | **Expense Service** (`expense-service`) | **ADOPTED** *(absorbs Budgets `EXP-09`)* | Owns Transactions (5 `DEC-13` types), Categories, CSV/Excel Import Pipeline, Transaction Export, and **Budgets (`EXP-09`)**. Budgets reference `Category` entities owned by `expense-service` and aggregate directly over monthly expenses; placing Budgets in `analytics-service` would cause cross-DB category drift (`OQ-27`) or circular REST calls. |
| 5 | **Budget and Analytics Service** → refined to **Analytics Service** (`analytics-service`) | **ADOPTED (Focused Scope)** | Owns **Overview Dashboard projections (`DASH-01`–`08`)**, **deterministic financial calculations (`BR-09`, `AI-11`)**, **month-over-month comparisons (`EXP-10`)**, **Net Worth partial-completeness logic (`BR-05`)**, and the **sourced FX conversion boundary (`BR-15`)**. Stays strictly downstream of `expense-service` and `portfolio-service` (zero cycles). |
| 6 | **Portfolio Service** (`portfolio-service`) | **ADOPTED** | Isolates read-only external investment data (`PORT-*`, `MCP-*`), canonical `Holding`/`Instrument`/`PortfolioSnapshot`/`MarketDataPoint`, provider capability map, and the **GATED `PortfolioProviderAdapter`** (`DEC-14` INDmoney MCP). |
| 7 | **News Service** (`news-service`) | **ADOPTED** | Isolates India & US financial news ingestion (`NEWS-*`), **GATED `NewsProviderAdapter`** (`DEC-15` Marketaux/GNews), user `WatchlistItem`, `ArticleBookmark`, and explainable non-causal holding/watchlist matching (`BR-11`, `AC-10`). |
| 8 | **AI CFO Service** (`ai-cfo-service`) | **ADOPTED** | Isolates Spring AI + Gemini Developer API orchestration (`AI-*`), platform `GEMINI_API_KEY` (`DEC-11`), read-only tool allowlist & turn caps (`AI-16`), prompt-injection & advice-boundary guards (`BR-13`), Conversations, and user-approved Financial Memory (`AI-07`). |
| 9 | **Notification Service** | **DEFERRED (Post-MVP `M11`)** | **Not justified in MVP.** BRD v1.0 requires only 2 transactional auth emails (`IAM-01` email verification, `IAM-05` password recovery); budget alerts, push notifications, and scheduled monthly AI report emails (`AI-08`) are out of MVP scope (`OQ-33`, `OQ-57`). `identity-service` uses a pluggable `EmailSender` adapter (Mailpit in dev, SES/SMTP in prod). Extract `notification-service` via RabbitMQ in `M11` when multi-service notifications arrive. |

**Finalized MVP Service Count: 8 Independently Deployable Microservices** (plus the React + Vite + TypeScript Web SPA).

---

## 2. Detailed Microservice Boundary Specifications

---

### 2.1 `api-gateway` (API Gateway / Edge Service)

| Dimension | Specification |
|---|---|
| **Business Responsibility** | Single HTTP/HTTPS edge ingress for the responsive web app (and future mobile app). Routes external requests to backend microservices, enforces edge rate limiting, CORS, TLS/security headers, correlation-ID minting, and defense-in-depth JWT verification. |
| **Scope & Non-Responsibilities** | **In scope:** Path-based routing (`/api/v1/...`), Redis-backed rate limiting (per-IP & per-user), CORS policy, stripping untrusted client headers (`X-User-Id`, `X-Internal-*`), minting `X-Correlation-Id`, caching `identity-service` JWKS for early `401` rejection.<br>**Non-responsibilities:** Zero business logic, zero domain data aggregation (no BFF monolith), zero database persistence, zero external financial provider calls, zero Gemini API calls. |
| **Owned Data** | None persistent. Ephemeral Redis rate-limit counters and in-memory/Redis JWKS public-key cache + token-revocation cache (`jti` denylist). |
| **Exposed REST Interfaces (Conceptual)** | Proxies all public `/api/v1/{auth,me,consents,connections,transactions,categories,budgets,imports,dashboard,portfolio,news,watchlist,ai}/**` endpoints; exposes `/actuator/health` internally only. |
| **Dependencies on Other Services** | Reads public JWKS from `identity-service` (cached); forwards requests synchronously over REST to all 7 domain microservices. |
| **Events Published & Consumed** | **Published:** None (emits structured access logs & OpenTelemetry traces).<br>**Consumed:** Optional `identity.session.revoked.v1` (or reads shared Redis revocation key written by `identity-service`). |
| **Independent Deployment Boundary** | `services/api-gateway/` · Independent Spring Cloud Gateway container, scaled horizontally purely on edge request concurrency & TLS throughput. |
| **Failure & Availability Considerations** | Stateless, multi-replica behind AWS ALB (`M10`). If Redis rate-limit store degrades, apply configurable fail-open/local-fallback policy for non-AI routes while fail-closed/conservative limits protect Gemini AI routes (`OQ-45`). Downstream service outage returns isolated `503` for that route only — unaffected routes stay `200 OK` (`BR-16`). |

---

### 2.2 `identity-service` (Identity, Authentication, Profile & Data Rights)

| Dimension | Specification |
|---|---|
| **Business Responsibility** | System of record for user identities, authentication (email/password + Google OIDC), asymmetric JWT/JWKS token issuance, session/refresh revocation, user profile/preferences (`IAM-01`–`IAM-05`), transactional auth email dispatch, and cross-service account export/deletion orchestration (`IAM-06`). |
| **Scope & Non-Responsibilities** | **In scope:** Registration, password hashing, email verification & single-use recovery tokens, Google OAuth/OIDC verification & account linking (`OQ-18`), JWT signing (`RS256`/`ES256`) & public JWKS endpoint, refresh-token rotation & revocation, UserProfile (`displayName`, `locale`, `timeZone`, `preferredCurrency` defaulting to `INR`), platform ToS acceptance (`OQ-23`), initiating `IAM-06` export/deletion workflows, sending auth verification/reset emails via `EmailSender` adapter.<br>**Non-responsibilities:** Does NOT store external financial provider OAuth tokens (owned by `consent-service`), does NOT store financial transactions/holdings/news/AI chats. |
| **Owned Data (Conceptual)** | `User`, `UserProfile`, `AuthIdentity` (local/Google links), `RefreshSession`, `VerificationToken` (single-use, time-limited), `DataRightsRequest` (export/deletion job status). |
| **Exposed REST Interfaces (Conceptual)** | Public: `/api/v1/auth/{register,login,oauth/google,refresh,logout,verify-email,password-reset}`, `/.well-known/jwks.json`, `/api/v1/me/{profile,sessions,export-requests,deletion-requests}`.<br>Internal (read-only): `/internal/v1/users/me/preferences` (consumed by `analytics-service` / `ai-cfo-service` using user's JWT). |
| **Dependencies on Other Services** | **Zero synchronous dependencies on other FinMind microservices.** External: Google OIDC, Transactional Email Provider (`OQ-15`). |
| **Events Published & Consumed** | **Published (RabbitMQ):** `identity.session.revoked.v1`, `identity.user.deletion-requested.v1`, `identity.user.export-requested.v1`, `audit.event.v1`.<br>**Consumed (RabbitMQ):** `datarights.service-export.completed.v1`, `datarights.service-deletion.completed.v1` (tracks completion per service for `IAM-06`). |
| **Independent Deployment Boundary** | `services/identity-service/` · Independent Spring Boot app + dedicated PostgreSQL `identity_db` + Redis (revocation denylist & login brute-force counters). |
| **Failure & Availability Considerations** | High-criticality foundation service. Short-lived JWTs + cached JWKS allow already-authenticated users to continue reading unaffected services briefly if `identity-service` experiences transient degradation; login/refresh/registration require `identity-service` availability. |

---

### 2.3 `consent-service` (Consent Governance, Encrypted Token Vault & Audit Trail)

| Dimension | Specification |
|---|---|
| **Business Responsibility** | System of record for purpose-specific user consent (`IAM-07`, `BR-03`), external provider connection lifecycle, **KMS envelope-encrypted external OAuth token storage (`A-SEC-09`, `A-MCS-02`)**, and centralized **immutable redacted audit logging (`A-MCS-07`)**. |
| **Scope & Non-Responsibilities** | **In scope:** Presenting & recording versioned provider consent scopes (`portfolio:read`, `market:read` — strictly rejecting write scopes like `insights:write`), managing `ExternalConnection` state (`CONNECTED`, `EXPIRED`, `REVOKED`, `ERROR`), encrypting/decrypting/refreshing/revoking external OAuth tokens via KMS boundary, persisting immutable redacted `AuditEvent` records published by all services, answering user consent/connection queries.<br>**Non-responsibilities:** Does NOT execute portfolio MCP tool calls or map financial holdings (`portfolio-service`), does NOT manage user login passwords or FinMind JWT issuance (`identity-service`). |
| **Owned Data (Conceptual)** | `ConsentRecord`, `ExternalConnection`, `EncryptedTokenSecret` (KMS-wrapped DEK + ciphertext), `AuditEvent` (append-only, redacted). |
| **Exposed REST Interfaces (Conceptual)** | Public: `/api/v1/consents/**`, `/api/v1/connections/**` (list, status, initiate/complete consent, disconnect/revoke).<br>Internal (service-authenticated + user JWT): `/internal/v1/connections/{provider}/access-token` (returns short-lived scoped access token only if active consent exists — strictly audited; never returns raw refresh token to caller), `/internal/v1/connections/{provider}/revoke`. |
| **Dependencies on Other Services** | **Zero synchronous dependencies on other FinMind microservices** (validates JWT via cached `identity-service` JWKS). External: KMS / Secrets Manager; provider OAuth `/token` and `/revoke` endpoints (gated `DEC-14`). |
| **Events Published & Consumed** | **Published (RabbitMQ):** `consent.granted.v1`, `consent.revoked.v1` (triggers immediate cleanup/cache purge in `portfolio-service` and `analytics-service`).<br>**Consumed (RabbitMQ):** `audit.event.v1` (from all 7 services), `identity.user.deletion-requested.v1` (revokes all external tokens & records statutory audit retention per `OQ-21`/`OQ-22`), `identity.user.export-requested.v1`. |
| **Independent Deployment Boundary** | `services/consent-service/` · Independent high-security Spring Boot app + dedicated PostgreSQL `consent_audit_db` + strict KMS IAM role. |
| **Failure & Availability Considerations** | If `consent-service` is down, external portfolio refreshes halt safely (serving stale cached snapshots in `portfolio-service` per `A-ERR-01`) while **manual expenses (`expense-service`) and news (`news-service`) remain 100% unaffected (`BR-16`)**. RabbitMQ buffers `audit.event.v1` messages durably until `consent-service` recovers (zero audit loss). |

---

### 2.4 `expense-service` (Transactions, Categories, Budgets & CSV/Excel Import)

| Dimension | Specification |
|---|---|
| **Business Responsibility** | Authoritative system of record for user-managed cash inflows/outflows across all five `DEC-13` transaction types (`income`, `expense`, `transfer`, `refund`, `investment_contribution`), configurable categories (`EXP-03`), monthly category/overall budgets (`EXP-09`), two-step CSV (and progressive Excel) import pipeline (`EXP-04`–`EXP-06`), filtered history (`EXP-07`), deterministic period totals (`EXP-08`), and transaction export (`EXP-12`). |
| **Scope & Non-Responsibilities** | **In scope:** Manual transaction CRUD with audit events, default & user categories, informational budget CRUD & budget utilization status, CSV/Excel upload → column mapping → locale validation → duplicate detection → preview → explicit user commit → downloadable rejection report (`BR-07`, `BR-08`), deterministic per-period aggregation, extension hook for future `EXP-11` (`M11`).<br>**Non-responsibilities:** Does NOT compute cross-domain portfolio/net-worth views (`analytics-service`), does NOT call Gemini, INDmoney, or News providers, does NOT move money (`EXP-09`). |
| **Owned Data (Conceptual)** | `Transaction` (fixed-precision `BigDecimal`, ISO-4217 currency, `LocalDate` transaction date, 5 types), `Category`, `Budget`, `ImportBatch`, `ImportRowPreview` (ephemeral/staged rows + validation/duplicate flags). |
| **Exposed REST Interfaces (Conceptual)** | Public: `/api/v1/transactions/**` (CRUD, search/filter/paginate, export), `/api/v1/categories/**`, `/api/v1/budgets/**` (CRUD & status), `/api/v1/imports/**` (upload, mapping, preview, commit, rejection-report).<br>Internal (user JWT): `/internal/v1/expenses/period-summary`, `/internal/v1/expenses/category-breakdown`, `/internal/v1/expenses/budget-status` (consumed by `analytics-service` and `ai-cfo-service`). |
| **Dependencies on Other Services** | **Zero synchronous dependencies on ANY other FinMind microservice or external financial provider!** *(Guarantees `BR-16` and `AC-16` by architectural construction.)* Validates JWT locally via cached `identity-service` JWKS. |
| **Events Published & Consumed** | **Published (RabbitMQ):** `expense.transactions.changed.v1` (on manual CRUD or committed import batch — triggers `analytics-service` projection refresh), `audit.event.v1`, `datarights.service-export.completed.v1`, `datarights.service-deletion.completed.v1`. *(Note: optional `expense.import.parse-requested.v1` explicitly deferred from MVP per `PF-05` / `OQ-29`.)*<br>**Consumed (RabbitMQ):** `identity.user.deletion-requested.v1`, `identity.user.export-requested.v1`. |
| **Independent Deployment Boundary** | `services/expense-service/` · Independent Spring Boot app + dedicated PostgreSQL `expense_db`. |
| **Failure & Availability Considerations** | Core MVP availability anchor (`AC-16`). Completely isolated from AI, News, and INDmoney failures. Import commit is strictly idempotent (`A-NFR-04`, `BR-07`) and transactional within `expense_db`. |

---

### 2.5 `analytics-service` (Dashboard Projections, Deterministic Calculations & FX Boundary)

| Dimension | Specification |
|---|---|
| **Business Responsibility** | Consolidated Financial Overview Dashboard backend (`DASH-01`–`DASH-08`), cross-domain **deterministic financial calculation engine (`BR-09`, `AI-11`, `AC-17`)**, spending month-over-month comparisons with incomplete-period disclosure (`EXP-10`), partial Net Worth assembly (`DASH-07`, `BR-05`), and the **sourced FX conversion boundary (`BR-15`, `DEC-12`)**. |
| **Scope & Non-Responsibilities** | **In scope:** Aggregating expense cash flow, savings, spending trends, portfolio value/allocation, and Net Worth components with explicit `completeness=PARTIAL` and per-widget `freshness` metadata (`DASH-08`); deterministic calculation library (`savingsRate`, `cashFlow`, `allocationPercent`, `portfolioReturns`, `momComparison`) exposed to Dashboard and `ai-cfo-service`; fetching/caching sourced FX rates with source + timestamp (`OQ-12`).<br>**Non-responsibilities:** Does NOT own raw transactions (`expense-service`), raw holdings (`portfolio-service`), or budgets (`expense-service`); does NOT perform LLM inference (`ai-cfo-service`); never queries another service's database directly. |
| **Owned Data (Conceptual)** | `DashboardReadProjection` (optional user-scoped materialized summary snapshots with source timestamps), `FxRateSnapshot` (base/quote currency, rate as `BigDecimal`, source provider, effective timestamp — pending `OQ-12`). |
| **Exposed REST Interfaces (Conceptual)** | Public: `/api/v1/dashboard/{overview,cash-flow,savings,trends,allocation,net-worth}`, `/api/v1/analytics/spending-comparison`.<br>Internal (user JWT): `/internal/v1/analytics/calculations/{savings-rate,cash-flow,allocation,returns,period-comparison}` (deterministic tool backend for `ai-cfo-service`). |
| **Dependencies on Other Services** | Synchronous REST (user JWT, circuit-broken): `expense-service`, `portfolio-service` (optional — degrades gracefully if disconnected/down), `identity-service` (read-only profile currency/time zone). External: Sourced FX Rate Provider (pending `OQ-12`). |
| **Events Published & Consumed** | **Published (RabbitMQ):** `audit.event.v1`, `datarights.service-export.completed.v1` *(reconciled `PF-02`)*, `datarights.service-deletion.completed.v1`.<br>**Consumed (RabbitMQ):** `expense.transactions.changed.v1`, `portfolio.snapshot.updated.v1`, `consent.revoked.v1` (invalidates/clears portfolio read projections), `identity.user.export-requested.v1` *(reconciled `PF-02`)*, `identity.user.deletion-requested.v1`. |
| **Independent Deployment Boundary** | `services/analytics-service/` · Independent Spring Boot app + dedicated PostgreSQL `analytics_db` + Redis (short-TTL dashboard read cache for `A-NFR-01` p95 < 2s target & FX rate cache). |
| **Failure & Availability Considerations** | If `portfolio-service` or FX provider is unavailable, `analytics-service` still serves expense/cash-flow dashboard widgets and returns explicit `partial=true`, `unavailableSources`, and per-currency non-converted totals (`BR-05`, `BR-15`, `BR-16`). |

---

### 2.6 `portfolio-service` (Read-Only Portfolio & Gated INDmoney MCP Adapter)

| Dimension | Specification |
|---|---|
| **Business Responsibility** | Strictly **read-only** investment visibility (`PORT-01`–`PORT-09`, `MCP-01`–`MCP-07`): manages canonical portfolio snapshots, holdings, instrument reference metadata, market data points with delay classification (`PORT-07`), provider capability matrix (`MCP-01`), and the anti-corruption **`PortfolioProviderAdapter`** (INDmoney MCP candidate — **GATED under `DEC-14`**). |
| **Scope & Non-Responsibilities** | **In scope:** Discovering/maintaining provider capability matrix; invoking read-only provider tools using per-user short-lived tokens fetched on demand from `consent-service` (`McpSyncHttpClientRequestCustomizer`, `A-MCS-01`); mapping external payloads into canonical models preserving original source IDs, ISO currency, valuation time, retrieval time, and delay class (`BR-04`, `MCP-04`); strict read-only tool allowlist & response-size/schema guards (Spike 2 & Spike 6); serving stale cached snapshots with explicit stale labels during provider outages (`A-ERR-01`); exposing read-only holding symbols to `news-service` and `analytics-service`/`ai-cfo-service`.<br>**Non-responsibilities:** **ZERO write/trade/order/redemption/transfer paths (`BR-02`, `PORT-09`)**; does NOT store raw refresh tokens or KMS keys (`consent-service`); does NOT fabricate missing fields or sector classifications (`PORT-02`, `PORT-05`). |
| **Owned Data (Conceptual)** | `PortfolioSnapshot`, `Holding`, `Instrument`, `MarketDataPoint`, `ProviderCapabilityMap` (versioned tool/field support matrix). |
| **Exposed REST Interfaces (Conceptual)** | Public: `/api/v1/portfolio/{summary,holdings,holdings/{id},allocation,capabilities,refresh}`, `/api/v1/market-data/{instrumentId}`.<br>Internal (user JWT): `/internal/v1/portfolio/{summary,holdings,symbols}` (consumed by `analytics-service`, `news-service`, `ai-cfo-service`). |
| **Dependencies on Other Services** | Synchronous REST (user JWT): `consent-service` (active consent verification + short-lived scoped token broker). External: INDmoney MCP Server (**GATED `DEC-14`**). |
| **Events Published & Consumed** | **Published (RabbitMQ):** `portfolio.snapshot.updated.v1`, `audit.event.v1`, `datarights.service-export.completed.v1`, `datarights.service-deletion.completed.v1`.<br>**Consumed (RabbitMQ):** `consent.revoked.v1` (immediately stops syncs & executes documented snapshot cleanup policy `OQ-38`), `portfolio.sync.requested.v1` (async background/manual refresh worker), `identity.user.deletion-requested.v1`, `identity.user.export-requested.v1`. |
| **Independent Deployment Boundary** | `services/portfolio-service/` · Independent Spring Boot app + dedicated PostgreSQL `portfolio_db` + Redis (stale-aware snapshot cache & per-provider rate-limit guard `MCP-05`). |
| **Failure & Availability Considerations** | Protected by Resilience4j `TimeLimiter` + bounded `Retry` + `CircuitBreaker` + `64 KB`/configured payload cap (Spike 6). On provider failure/timeout/429, serves cached snapshot marked `stale=true` with last refresh timestamp (`A-ERR-01`), or returns `UNAVAILABLE` with `totalValue=null` (`AC-13`) if never synced. Never blocks `expense-service`. |

---

### 2.7 `news-service` (Financial News Intelligence, Watchlist & Non-Causal Matching)

| Dimension | Specification |
|---|---|
| **Business Responsibility** | India (NSE/BSE) and US (NYSE/NASDAQ) financial news retrieval (`NEWS-01`), attributed display metadata (`NEWS-02`), search & filtering (`NEWS-03`, `NEWS-06`), user watchlists (`NEWS-04`), private bookmarks (`NEWS-09`), publication/event timestamp normalization (`NEWS-07`), optional story deduplication (`NEWS-08`), and explainable **non-causal** relevance matching to holdings/watchlist (`NEWS-05`, `BR-11`, `AC-10`). |
| **Scope & Non-Responsibilities** | **In scope:** Provider-agnostic **`NewsProviderAdapter`** (Marketaux REST unapproved candidate / GNews fallback — **GATED `DEC-15`**); storing strictly permitted metadata/short snippets + original publisher attribution & canonical URL (`A-NMC-02`, `A-NMC-03` — never full copyrighted article bodies); canonical company/ticker normalization (`OQ-11`); attaching explicit `matchReason` and `causalClaim=false`; marking all external news text as untrusted data (`A-NMC-05`).<br>**Non-responsibilities:** Does NOT execute LLM summaries (`ai-cfo-service`), does NOT store portfolio holdings (`portfolio-service`), never asserts that news caused portfolio gain/loss (`BR-11`). |
| **Owned Data (Conceptual)** | `NewsArticle` (provider ID, headline, publisher, UTC `publishedAt`, optional `eventAt`, permitted snippet, canonical `sourceUrl`, normalized entity tags), `WatchlistItem` (user-scoped), `ArticleBookmark` (user-scoped), `EntityAliasMap` (NSE/BSE/US ticker/company dictionary). |
| **Exposed REST Interfaces (Conceptual)** | Public: `/api/v1/news` (feed + filters), `/api/v1/news/search`, `/api/v1/news/relevant`, `/api/v1/watchlist/**`, `/api/v1/news/bookmarks/**`.<br>Internal (user JWT): `/internal/v1/news/{search,relevant,article-metadata}` (consumed by `ai-cfo-service`). |
| **Dependencies on Other Services** | Synchronous REST (optional, circuit-broken, user JWT): `portfolio-service` (`/internal/v1/portfolio/symbols`) to retrieve user holding tickers for `NEWS-05` matching; degrades gracefully to watchlist-only matching if `portfolio-service` is disconnected/down. External: Financial News Provider (**GATED `DEC-15`**). |
| **Events Published & Consumed** | **Published (RabbitMQ):** `audit.event.v1`, `datarights.service-export.completed.v1`, `datarights.service-deletion.completed.v1`.<br>**Consumed (RabbitMQ):** `consent.revoked.v1` *(reconciled `PF-01`: clears `HOLDING_REF` relevance matches while retaining `WATCHLIST` matches)*, `identity.user.deletion-requested.v1` (deletes user watchlist & bookmarks), `identity.user.export-requested.v1`. |
| **Independent Deployment Boundary** | `services/news-service/` · Independent Spring Boot app + dedicated PostgreSQL `news_db` + Redis (shared feed/search response cache respecting provider quotas & TTLs). |
| **Failure & Availability Considerations** | Scheduled/cached ingestion shields users from provider rate limits (`429`). On provider outage, serves cached articles labelled with last-updated time, exposes explicit feed error/retry state (`A-ERR-02`), and signals `ai-cfo-service` so AI discloses missing news context (`AI-15`). |

---

### 2.8 `ai-cfo-service` (Conversational AI CFO, Tools, Conversations & Approved Memory)

| Dimension | Specification |
|---|---|
| **Business Responsibility** | Conversational financial assistant (`AI-01`–`AI-07`, `AI-10`–`AI-16`) powered by Spring AI + Google Gemini Developer API (`DEC-09`, platform-managed server key `DEC-11`), coordinating strictly read-only, user-scoped domain tools across expenses, budgets, analytics, portfolio, and news while persisting user conversations and **user-approved financial memory** (`AI-07`, `AC-14`). |
| **Scope & Non-Responsibilities** | **In scope:** Spring AI `ChatClient`, prompt & tool-schema versioning (`A-ORC-05`), server-side JWT identity propagation into downstream REST tools (zero `userId` LLM tool parameter — Spike 4), strict read-only tool allowlist & max-calls-per-turn cap (`AI-16`, `BR-02`), wrapping all external news/MCP text in `<untrusted_data>` delimiters (`A-AIR-08`), output policy validation blocking directive buy/sell advice (`BR-13`) and secret leakage (`AC-15`), structured provenance/freshness/partial-data response envelopes (`BR-10`, `AC-12`, `AC-13`), conversation history & user-approved memory CRUD/opt-out/deletion (`AC-14`), Gemini latency/token/cost telemetry (`A-OBS-03`).<br>**Non-responsibilities:** **ZERO direct database access to any other service**; **ZERO free-form financial arithmetic** (`BR-09`); **ZERO write/trade/consent-modifying tools** (`A-SEC-23`, `BR-02`); never exposes `GEMINI_API_KEY` to browser or logs (`AC-15`). |
| **Owned Data (Conceptual)** | `Conversation`, `ChatMessage` (role, content, redacted tool-call references per `OQ-43`, model version, token counts, citations), `FinancialMemory` (explicitly user-approved context items, status, approval timestamp, retention flag per `OQ-42`). |
| **Exposed REST Interfaces (Conceptual)** | Public: `/api/v1/ai/conversations/**` (create, list, get, post message, delete), `/api/v1/ai/memory/**` (inspect, approve/create, edit, delete, toggle optional memory). |
| **Dependencies on Other Services** | Synchronous REST (user JWT propagated server-side, circuit-broken): `analytics-service`, `expense-service`, `portfolio-service`, `news-service`, `identity-service` (read-only profile preferences). External: Google Gemini Developer API (Paid Tier for prod privacy). **No other FinMind microservice calls `ai-cfo-service` (strictly top of DAG).** |
| **Events Published & Consumed** | **Published (RabbitMQ):** `audit.event.v1`, `datarights.service-export.completed.v1`, `datarights.service-deletion.completed.v1`.<br>**Consumed (RabbitMQ):** `identity.user.deletion-requested.v1` (purges conversations, messages, derived summaries & memory per `A-MEM-04`, `OQ-21`), `identity.user.export-requested.v1`. |
| **Independent Deployment Boundary** | `services/ai-cfo-service/` · Independent Spring Boot + Spring AI app + dedicated PostgreSQL `ai_cfo_db` + Redis (per-user daily message/token quota tracking `OQ-45`) + Secrets Manager access for `GEMINI_API_KEY`. |
| **Failure & Availability Considerations** | Highest latency variance (LLM + multi-tool hops). Enforces per-tool timeouts and overall turn budget; if one tool fails, marks `partial=true` and names `failedSources` (`AI-15`, `AC-13`). If Gemini API is unavailable, returns graceful `503` with `correlationId` (`A-ERR-03`) while all non-AI FinMind features remain 100% operational (`AC-16`). |
