# FinMind — Internal Microservice REST API Contracts (`/internal/v1/`)

| Field | Value |
|---|---|
| SDD Phase | Phase 3 — API and Event Contract Specifications |
| Status | **Proposed — Pending Product-Owner & Security Review** |
| Date | 10 December 2026 |
| OpenAPI 3.1 Spec | [internal-services.v1.yaml](../../contracts/openapi/internal-services.v1.yaml) *(strictly separated from public specs)* |
| Total Internal Endpoints | **21** `/internal/v1/` endpoints across 6 services (`ai-cfo-service` = 0, top of DAG; `api-gateway` = 0) |
| Exposure Rule | **NEVER exposed to browsers.** Blocked at `api-gateway` (`403 INTERNAL_ROUTE_FORBIDDEN`) and restricted to private Docker network / AWS VPC security groups. |
| Governing Decisions | [ADR-002](../architecture/architecture-decisions.md#adr-002), [ADR-004](../architecture/architecture-decisions.md#adr-004), [ADR-007](../architecture/architecture-decisions.md#adr-007), [ADR-008](../architecture/architecture-decisions.md#adr-008), [ADR-013](../architecture/architecture-decisions.md#adr-013) |

---

## 1. Internal Authentication, Zero-Trust Propagation & Correlation Rules

1. **Propagated User JWT (`ADR-007`):** Every user-scoped `/internal/v1/` call carries `Authorization: Bearer <user_jwt>` propagated server-side from the caller's Spring `SecurityContextHolder`. The callee **independently validates** the JWT signature, `iss`, `aud`, `exp` against `identity-service` JWKS and extracts `userId = sub`. **Unsigned `X-User-Id` headers are never trusted (`BR-01`, Spike 4).**
2. **Service-to-Service Identity (`A-SEC-06`):** High-privilege internal endpoints (`consent-service` token broker) require BOTH the propagated User JWT AND authenticated service identity (mTLS / signed service credential header `X-Service-Auth` verified exclusively for `portfolio-service`).
3. **Correlation & Tracing (`A-OBS-05`):** Every internal call MUST forward `X-Correlation-Id` and W3C `traceparent`; callees mirror `X-Correlation-Id` in responses and errors.
4. **Acyclic DAG Guarantee:** All 21 internal REST calls flow strictly downward across the 4 architecture layers (`Layer 4: ai-cfo → Layer 3: analytics/news → Layer 2: expense/portfolio → Layer 1: identity/consent`). Zero circular synchronous calls exist.
5. **Cross-Service `IAM-06` Export & Deletion:** Executed **strictly asynchronously over RabbitMQ** (`identity.user.export-requested.v1` / `identity.user.deletion-requested.v1` → `datarights.service-*.completed.v1`) per `ADR-004` and `ADR-005` — never via blocking internal REST fan-out. See [rabbitmq-event-catalog.md](rabbitmq-event-catalog.md).
6. **Gateway-to-Backend Routing:** `api-gateway` routes `/api/v1/**` directly to each owning service's public controller and fetches `GET /.well-known/jwks.json` from `identity-service` (`2s` timeout, 2 startup retries, cached JWKS fallback) while reading Redis `id:rev:<jti>` for fast revocation checks.

---

## 2. Internal Endpoint Inventory by Owning Service (`21` Endpoints)

### 2.1 `identity-service` (1 Internal Endpoint — Layer 1)

| # | Method & Path | Calling Service(s) | Auth & AuthZ | Timeout / Retry / Idempotency | Request / Response & Error Propagation |
|---:|---|---|---|---|---|
| 1 | `GET /internal/v1/users/me/preferences` | `analytics-service`, `ai-cfo-service` | Propagated User JWT (`sub`) | `1.5s` read · `1` retry (50ms jitter) · Idempotent | **Req:** None.<br>**Res (`200`):** `{ userId, emailVerified, accountStatus, preferredCurrency ("INR"), timeZone ("Asia/Kolkata"), locale ("en-IN") }`.<br>**Errors:** `401` propagated to caller; on `503`/`504` caller falls back to default `INR`/UTC with explicit disclosure. |

### 2.2 `consent-service` (2 Internal Endpoints — Layer 1)

| # | Method & Path | Calling Service(s) | Auth & AuthZ | Timeout / Retry / Idempotency | Request / Response & Error Propagation |
|---:|---|---|---|---|---|
| 2 | `POST /internal/v1/connections/{provider}/access-token` | **`portfolio-service` ONLY** | Propagated User JWT + Service Auth (`portfolio-service` allowlist) · Verifies `consent_records.status = 'ACTIVE'` & read-only scopes | `2.0s` read · `1` retry on transient network · Idempotent (returns cached valid token or refreshes atomically) | **Req:** `{ requiredScopes: ["portfolio:read"] }` (rejects `insights:write` with `403`).<br>**Res (`200`):** `{ connectionId, consentRecordId, providerCode, accessToken (short-lived, NEVER logged or persisted by caller), expiresAt, grantedScopes[] }`. *(NEVER returns refresh token or KMS DEK!)*<br>**Errors:** `401` pass-through; `403 CONSENT_REQUIRED` / `SCOPE_VIOLATION_WRITE_FORBIDDEN` fail closed; `503 PROVIDER_RECONNECT_REQUIRED` stops sync & surfaces reconnect state (`A-ERR-05`). Emits audited `TOKEN_BROKER_ISSUED` (`A-MCS-07`). |
| 3 | `POST /internal/v1/connections/{provider}/revoke` | `portfolio-service` | Propagated User JWT + Service Auth | `4.0s` · `0` automatic retries without `Idempotency-Key` · Idempotent | **Req:** `{ reason ("USER_DISCONNECT" | "UPSTREAM_INVALID_GRANT") }`.<br>**Res (`200`):** `{ providerCode, status: "REVOKED", tokenPurged: true, providerRevokeStatus }`.<br>**Errors:** Local purge succeeds atomically; transient upstream `/revoke` error tracked as `FAILED_RETRYING`. |

### 2.3 `expense-service` (4 Internal Read-Only Endpoints — Layer 2)

| # | Method & Path | Calling Service(s) | Auth & AuthZ | Timeout / Retry / Idempotency | Request / Response & Error Propagation |
|---:|---|---|---|---|---|
| 4 | `GET /internal/v1/expenses/period-summary` | `analytics-service`, `ai-cfo-service` | Propagated User JWT (`sub` scoped) | `2.5s` · `1` retry · Idempotent | **Query:** `fromDate`, `toDate` (required ISO `YYYY-MM-DD`).<br>**Res (`200`):** Deterministic 5-type `DEC-13` totals grouped by ISO currency (`ExpensePeriodSummaryResponse`), `isPeriodComplete`, `coverageDisclosure`.<br>**Errors:** `401` pass-through; `503`/`504` → `analytics-service` / `ai-cfo-service` marks `partial=true`, `failedSources=["expenses"]`. |
| 5 | `GET /internal/v1/expenses/category-breakdown` | `analytics-service`, `ai-cfo-service` | Propagated User JWT (`sub` scoped) | `2.5s` · `1` retry · Idempotent | **Query:** `fromDate`, `toDate`, `txType` (`EXPENSE` default | `INCOME`), `currency?`.<br>**Res (`200`):** Per-currency category totals, `sharePct`, `transactionCount`. |
| 6 | `GET /internal/v1/expenses/budget-status` | `ai-cfo-service` | Propagated User JWT (`sub` scoped) | `2.5s` · `1` retry · Idempotent | **Query:** `periodYm` (required `YYYY-MM`).<br>**Res (`200`):** `BudgetStatusResponse` (overall + category limits, committed spend, remaining, utilization %, `isPeriodComplete`). |
| 7 | `GET /internal/v1/expenses/transactions` | `ai-cfo-service` | Propagated User JWT (`sub` scoped) | `2.5s` · `1` retry · Idempotent | **Query:** `fromDate`, `toDate`, `categoryId?`, `txType?`, `q?`, `limit` (`1..50`, hard server cap `50` preventing context bloat).<br>**Res (`200`):** Bounded list of `TransactionDto` (merchant & note fields marked `untrustedUserText: true` for `<untrusted_data>` framing). |

### 2.4 `analytics-service` (6 Internal Deterministic Calculation Endpoints — Layer 3)

All 6 endpoints execute tested Java `BigDecimal` calculations (`BR-09`, `AI-11`, `AC-17`), persist an immutable `analytics_db.calculation_runs` trace row (`correlationId`, `formulaVersion`), and return exact decimal strings:

| # | Method & Path | Calling Service(s) | Auth & AuthZ | Timeout / Retry / Idempotency | Request / Response & Error Propagation |
|---:|---|---|---|---|---|
| 8 | `GET /internal/v1/analytics/calculations/savings-rate` | `ai-cfo-service` | Propagated User JWT (`sub`) | `2.5s` · `1` retry · Idempotent | **Query:** `fromDate`, `toDate`, `reportingCurrency?`.<br>**Res (`200`):** `{ calculationRunId, dataStatus, savingsByCurrency[], calculationDisclosure (OQ-26), fxConversion, freshness }`. |
| 9 | `GET /internal/v1/analytics/calculations/cash-flow` | `ai-cfo-service` | Propagated User JWT (`sub`) | `2.5s` · `1` retry · Idempotent | **Query:** `fromDate`, `toDate`, `reportingCurrency?`.<br>**Res (`200`):** `{ calculationRunId, dataStatus, totalsByCurrency[], fxConversion, freshness }`. |
| 10 | `GET /internal/v1/analytics/calculations/period-comparison` | `ai-cfo-service` | Propagated User JWT (`sub`) | `2.5s` · `1` retry · Idempotent | **Query:** `currentPeriodYm`, `baselinePeriodYm?`, `currency?`.<br>**Res (`200`):** `{ calculationRunId, dataStatus, currentPeriod, baselinePeriod, currencyComparisons[], calculationDisclosure }`. |
| 11 | `GET /internal/v1/analytics/calculations/portfolio-allocation` | `ai-cfo-service` | Propagated User JWT (`sub`) | `3.0s` · `1` retry · Idempotent | **Query:** `groupBy` (`ASSET_CLASS` | `INSTRUMENT` | `SECTOR`), `reportingCurrency?`.<br>**Res (`200`):** `{ calculationRunId, dataStatus ("AVAILABLE"|"STALE"|"UNAVAILABLE"), buckets[], totalValue (nullable), fxConversion, freshness }`. |
| 12 | `GET /internal/v1/analytics/calculations/portfolio-returns` | `ai-cfo-service` | Propagated User JWT (`sub`) | `3.0s` · `1` retry · Idempotent | **Query:** `reportingCurrency?`.<br>**Res (`200`):** `{ calculationRunId, dataStatus, currencyReturns: [{ currency, investedValue, currentValue, unrealizedPnl, returnPct, returnMethod (OQ-36), valuationAt }], fxConversion, freshness }`. |
| 13 | `GET /internal/v1/analytics/calculations/net-worth-components` | `ai-cfo-service` | Propagated User JWT (`sub`) | `3.0s` · `1` retry · Idempotent | **Query:** `reportingCurrency?`.<br>**Res (`200`):** `{ calculationRunId, dataStatus, completenessStatus ("PARTIAL"|"COMPLETE"), missingCategories[], totalAssets, totalLiabilities, netWorthAmount (nullable), components[], fxConversion }`. |

### 2.5 `portfolio-service` (5 Internal Strictly Read-Only Endpoints — Layer 2)

| # | Method & Path | Calling Service(s) | Auth & AuthZ | Timeout / Retry / Idempotency | Request / Response & Error Propagation |
|---:|---|---|---|---|---|
| 14 | `GET /internal/v1/portfolio/summary` | `analytics-service`, `ai-cfo-service` | Propagated User JWT (`sub`) | `3.0s` · `1` retry · Idempotent | **Res (`200`):** `PortfolioSummaryResponse` — returns `dataStatus: "UNAVAILABLE"` with `null` totals if disconnected (`AC-13`), or `STALE` cached snapshot if upstream provider is down (`A-ERR-01`). |
| 15 | `GET /internal/v1/portfolio/holdings` | `analytics-service`, `ai-cfo-service` | Propagated User JWT (`sub`) | `3.0s` · `1` retry · Idempotent | **Query:** `assetType?`, `marketCode?`, `q?`, `limit` (`1..50`, cap `50`).<br>**Res (`200`):** Bounded holdings list with `dataStatus`, `valuationAt`, `retrievedAt`, `classificationStatus`. |
| 16 | `GET /internal/v1/portfolio/holdings/{holdingId}` | `ai-cfo-service` | Propagated User JWT (`(holdingId, sub)`) | `2.5s` · `1` retry · Idempotent | **Res (`200`):** `HoldingDetailDto` · `404 RESOURCE_NOT_FOUND` on foreign ID. |
| 17 | `GET /internal/v1/portfolio/symbols` | **`news-service`** | Propagated User JWT (`sub`) | `2.0s` · `1` retry · Idempotent | **Res (`200`):** `{ dataStatus, symbols: [{ canonicalSymbol, exchange, isin, marketCode, instrumentName }] }`. **ZERO quantities, prices, balances, or P&L exposed (`cross-service-data-ownership.md`)!** On timeout/503, `news-service` degrades cleanly to watchlist-only matching. |
| 18 | `GET /internal/v1/portfolio/market-data/{instrumentId}` | `ai-cfo-service` | Propagated User JWT (`sub`) | `2.5s` · `1` retry · Idempotent | **Res (`200`):** `MarketDataPointDto` with mandatory `delayClass`, `asOfAt`, `retrievedAt`, `sourceProvider`. |

### 2.6 `news-service` (3 Internal Strictly Read-Only Endpoints — Layer 3)

| # | Method & Path | Calling Service(s) | Auth & AuthZ | Timeout / Retry / Idempotency | Request / Response & Error Propagation |
|---:|---|---|---|---|---|
| 19 | `GET /internal/v1/news/search` | `ai-cfo-service` | Propagated User JWT (`sub`) | `3.0s` · `1` retry · Idempotent | **Query:** `q?`, `ticker?`, `region?`, `from?`, `to?`, `limit` (`1..10`, hard cap `10`).<br>**Res (`200`):** Bounded attributed `NewsArticleDto[]` (metadata + permitted short snippet ONLY, `isUntrustedExternal: true`). |
| 20 | `GET /internal/v1/news/relevant` | `ai-cfo-service` | Propagated User JWT (`sub`) | `3.0s` · `1` retry · Idempotent | **Query:** `source` (`ALL` default | `HOLDING_REF` | `WATCHLIST`), `limit` (`1..10`, hard cap `10`).<br>**Res (`200`):** Matched articles with mandatory `matchReason`, `causalClaim: false`, `publisherName`, `publishedAt`, `sourceUrl`, `isUntrustedExternal: true`. |
| 21 | `GET /internal/v1/news/articles/{articleId}` | `ai-cfo-service` | Propagated User JWT (`sub`) | `2.0s` · `1` retry · Idempotent | **Res (`200`):** Single `NewsArticleDto` metadata (`404` if unknown). |

---

## 3. Summary of Internal Resilience Policies (`ADR-013`, Spike 6)

- **Circuit Breakers:** Every caller wraps its `RestClient` with a per-callee Resilience4j `CircuitBreaker` (`slidingWindowSize=10`, `minimumNumberOfCalls=5`, `failureRateThreshold=50%`, `waitDurationInOpenState=30s`).
- **Payload Size Caps:** Every internal REST client enforces a strict response-size cap (`512 KB` for internal calls; `64 KB`–`1 MB` tunable for external MCP/News calls) preventing memory exhaustion (`A-MCS-05`, Spike 6).
- **Zero Retries on Non-Idempotent Writes:** Only `GET` reads (and `Idempotency-Key` mutations) perform bounded retries (`maxAttempts=2`, `50–150ms` jitter); `400`, `401`, `403`, `404`, `422` are NEVER retried.
