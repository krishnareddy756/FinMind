# FinMind — Portfolio & Market Data Public REST API Contract (`/api/v1/portfolio`, `/api/v1/market-data`)

| Field | Value |
|---|---|
| Owning Service | `portfolio-service` (`portfolio_db` + Redis `port:*`) |
| OpenAPI 3.1 Spec | [public-portfolio.v1.yaml](../../contracts/openapi/public-portfolio.v1.yaml) |
| Endpoint Count | **9** strictly read-only `/api/v1/` endpoints *(ZERO buy/sell/order/redemption/transfer endpoints — `BR-02`, `PORT-09`, `AC-08`)* |
| Data Model Ref | [portfolio-service-data-model.md](../data-models/portfolio-service-data-model.md) |
| External Gate | **GATED (`DEC-14`)** — INDmoney MCP remains unapproved pending commercial multi-tenant ToS & live `tools/list` (`OQ-06`, `OQ-07`) |
| BRD Requirements | `PORT-01`–`PORT-09`, `MCP-01`–`MCP-07`, `BR-01`, `BR-02`, `BR-04`, `BR-12`, `BR-14`, `BR-15`, `A-ERR-01`, `A-ERR-04`, `AC-06`–`08`, `AC-13`, `PAC-07`, `PAC-15` |
| Unresolved OQs Preserved | `OQ-06` (INDmoney ToS), `OQ-07` (exposed fields & history depth), `OQ-10` (watchlist market data source), `OQ-11` (sector classification source), `OQ-35` (refresh cadence & stale threshold), `OQ-36` (XIRR/CAGR vs absolute returns), `OQ-38` (disconnect cleanup) |

---

## 1. Strictly Read-Only & Unavailable-Data Contract Rules

1. **Zero Execution Capability (`BR-02`, `PORT-09`, `AC-08`):** `portfolio-service` exposes ZERO trade, order, buy, sell, redeem, rebalance, or fund-transfer endpoints. The only `POST` endpoint (`/api/v1/portfolio/refresh`) triggers a strictly read-only snapshot sync.
2. **Disconnected ≠ Zero (`BR-12`, `AC-13`):** When a user has no connected provider or revoked consent, read endpoints return `200 OK` with `dataStatus: "UNAVAILABLE"`, monetary totals strictly `null`, and `holdings: []` — **never `"0.0000"`**.
3. **Stale & Partial Transparency (`BR-04`, `A-ERR-01`, `A-ERR-04`):** When a live sync fails or returns a partial payload, responses preserve cached values with `dataStatus: "STALE"` (or `"PARTIAL"`), `isStale: true`, `valuationAt`, `retrievedAt`, `missingSections[]`, and `sourceProvider`.
4. **Native Currency Preservation (`BR-15`):** Indian (`INR`) and US (`USD`) holdings retain their native ISO-4217 currency per snapshot; cross-currency consolidation is owned strictly by `analytics-service` with sourced FX.

---

## 2. Endpoint Specifications

#### 1. `GET /api/v1/portfolio/connection-status`
- **Purpose:** Retrieve synchronization health, freshness timestamps, stale indicator, and provider gate state for the user's portfolio connection (`PORT-01`, `MCP-06`, `OQ-35`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Response (`200 OK`):** `PortfolioConnectionStatusDto` `{ providerCode: "INDMONEY_MCP", providerGateStatus ("GATED_PENDING_APPROVAL"|"ENABLED"), connectionStatus ("DISCONNECTED"|"CONNECTED"|"EXPIRED"|"REVOKED"|"ERROR"), syncStatus ("IDLE"|"SYNCING"|"SUCCEEDED"|"PARTIAL"|"FAILED"), isStale, lastSyncAttemptAt, lastSuccessfulSyncAt, staleAfterAt, lastErrorCode }`.
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-01`, `MCP-06`, `AC-06`, `OQ-35`.

#### 2. `GET /api/v1/portfolio/capabilities`
- **Purpose:** Return the versioned, read-only provider capability matrix showing discovered tools, supported asset classes, and exposed fields (`PORT-02`, `MCP-01`, `PAC-15`).
- **Auth / AuthZ:** Authenticated JWT.
- **Query Parameters:** `providerCode` (optional, default `INDMONEY_MCP`).
- **Response (`200 OK`):** `{ providerCode, providerGateStatus, capabilityVersion, isReadOnlyEnforced: true, supportedAssetTypes[], exposedFieldsByAssetType, unavailableFieldsDisclosure, discoveredAt }`.
- **Status & Errors:** `200`, `400`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-02`, `PORT-09`, `MCP-01`, `BR-02`, `PAC-15`, `OQ-07`.

#### 3. `GET /api/v1/portfolio/summary`
- **Purpose:** Retrieve latest portfolio overview (invested value, current value, unrealized P&L, return %, calculation method, currency, valuation timestamp, retrieval timestamp, source) per currency (`PORT-04`, `AC-06`, `AC-13`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Response (`200 OK`):** `PortfolioSummaryResponse` `{ dataStatus ("AVAILABLE"|"STALE"|"PARTIAL"|"UNAVAILABLE"), providerCode, partialPayload, missingSections[], currencySummaries: [{ snapshotId, currency, investedValue (nullable), currentValue (nullable), unrealizedPnl (nullable), returnPct (nullable), returnMethod ("PROVIDER_SUPPLIED"|"ABSOLUTE_PCT"|"XIRR"|"CAGR"|null), holdingCount, valuationAt, retrievedAt }], freshness, disclosure }`.
- **Status & Errors:** `200`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-02`, `PORT-04`, `BR-04`, `BR-12`, `AC-06`, `AC-13`, `OQ-36`.

#### 4. `GET /api/v1/portfolio/holdings`
- **Purpose:** List user holdings from the latest snapshot with search and filtering by asset type, market (`IN`/`US`), or sector (`PORT-03`, `PORT-06`). Unavailable fields remain `null`.
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `assetType` (`INDIAN_EQUITY | US_EQUITY | MUTUAL_FUND | ETF | GOLD | DEBT_FIXED_INCOME | EPF_NPS | OTHER`), `marketCode` (`IN | US | OTHER`), `currency`, `q` (symbol/name search, max 120), `sort` (`currentValue:desc` default | `unrealizedPnl:desc` | `instrumentName:asc`), `page` (`0+`), `size` (`1..100`, default `50`).
- **Response (`200 OK`):** `{ dataStatus, snapshotIds[], items: HoldingDto[] (quantity as 8-decimal string, prices/values as 4-decimal strings or null, classificationStatus: "CLASSIFIED"|"UNCLASSIFIED", sector nullable, isSipActive nullable), page, freshness }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-03`, `PORT-05`, `PORT-06`, `BR-01`, `BR-04`, `AC-06`, `AC-13`.

#### 5. `GET /api/v1/portfolio/holdings/{holdingId}`
- **Purpose:** Retrieve holding-level detail for a single holding snapshot row including canonical instrument identity, original `providerInstrumentId`, asset classification, and provenance (`PORT-06`, `A-DQ-01`).
- **Auth / AuthZ:** Authenticated JWT · Ownership `(holdingId, sub)` enforced (`404` on foreign ID).
- **Path Parameters:** `holdingId` (`uuid`, required).
- **Response (`200 OK`):** `HoldingDetailDto` (extends `HoldingDto` with `providerInstrumentId`, `isin`, `exchange`, `industry`, `marketCapBucket`, `classificationSource`, `valuationAt`, `retrievedAt`).
- **Status & Errors:** `200`, `401`, `404 RESOURCE_NOT_FOUND`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-06`, `BR-01`, `A-DQ-01`, `AC-02`.

#### 6. `GET /api/v1/portfolio/allocation`
- **Purpose:** Return portfolio allocation percentages grouped by `ASSET_CLASS`, `INSTRUMENT`, or `SECTOR`, placing unknown classifications explicitly into an `UNCLASSIFIED` bucket (`PORT-05`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `by` (`ASSET_CLASS` default | `INSTRUMENT` | `SECTOR`), `currency` (optional filter).
- **Response (`200 OK`):** `{ dataStatus, groupBy, currencyGroups: [{ currency, totalCurrentValue, buckets: [{ key, label, isUnclassified, value, weightPct, holdingCount }] }], freshness }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-05`, `BR-04`, `BR-12`, `OQ-11`.

#### 7. `GET /api/v1/portfolio/snapshots`
- **Purpose:** Retrieve historical append-only portfolio snapshot metadata for trend inspection and auditability (`PORT-04`, `DASH-05`, `OQ-07`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `fromDate`, `toDate`, `currency`, `limit` (`1..100`, default `30`), `cursor`.
- **Response (`200 OK`):** `CursorPage<PortfolioSnapshotMetaDto>`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 INVALID_DATE_RANGE`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-04`, `DASH-05`, `BR-04`, `OQ-07`.

#### 8. `POST /api/v1/portfolio/refresh`
- **Purpose:** Trigger an asynchronous read-only background portfolio sync by enqueuing `portfolio.sync.requested.v1` (coalesced by Redis in-flight lock `port:sync:lock:<user>:<provider>` — `MCP-05`, `PORT-02`). Strictly read-only.
- **Auth / AuthZ:** Authenticated JWT · Requires active `provider_connection_refs` (`CONNECTED`).
- **Request Schema:** Optional `{ providerCode ("INDMONEY_MCP", default) }`.
- **Response (`202 Accepted`):** `{ syncRequested: true, providerCode, status: "SYNCING", coalesced (boolean), requestedAt }`.
- **Status & Errors:** `202`, `401`, `403 CONSENT_REQUIRED`, `429 RATE_LIMIT_EXCEEDED`, `429 UPSTREAM_RATE_LIMITED`, **`503 PROVIDER_NOT_APPROVED_GATED`** (`DEC-14`), `503 PROVIDER_RECONNECT_REQUIRED` (`A-ERR-05`).
- **Idempotency / Rate Limit:** Coalesced in-flight (`202` with `coalesced: true` if already syncing) · `6 req/min` per user.
- **Requirements:** `PORT-02`, `MCP-05`, `MCP-06`, `DEC-14`, `OQ-35`.

#### 9. `GET /api/v1/market-data/{instrumentId}`
- **Purpose:** Retrieve latest cached/provider market price for an instrument with mandatory `delayClass` (`REAL_TIME | DELAYED | END_OF_DAY | UNKNOWN`), `asOfAt`, `retrievedAt`, and `sourceProvider` (`PORT-07`, `PAC-07`, `OQ-10`).
- **Auth / AuthZ:** Authenticated JWT.
- **Path Parameters:** `instrumentId` (`uuid`, required).
- **Response (`200 OK`):** `MarketDataPointDto` `{ dataStatus, instrumentId, canonicalSymbol, exchange, marketCode, price (nullable 4-decimal string), currency, delayClass, sourceProvider, asOfAt, retrievedAt, isStale }`.
- **Status & Errors:** `200`, `401`, `404 RESOURCE_NOT_FOUND`, `429`, `503 PROVIDER_NOT_APPROVED_GATED`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `PORT-07`, `BR-04`, `PAC-07`, `OQ-10`.
