# FinMind — Dashboard & Analytics Public REST API Contract (`/api/v1/dashboard`, `/api/v1/analytics`)

| Field | Value |
|---|---|
| Owning Service | `analytics-service` (`analytics_db` + Redis `ana:*`) |
| OpenAPI 3.1 Spec | [public-analytics.v1.yaml](../../contracts/openapi/public-analytics.v1.yaml) |
| Endpoint Count | **8** public `/api/v1/` endpoints |
| Data Model Ref | [analytics-service-data-model.md](../data-models/analytics-service-data-model.md) |
| BRD Requirements | `DASH-01`–`DASH-08`, `EXP-10`, `PORT-04`, `PORT-05`, `BR-01`, `BR-04`–`06`, `BR-09`, `BR-14`–`16`, `DEC-12`, `DEC-13`, `AC-05`, `AC-06`, `AC-13`, `AC-16`, `PAC-05`, `PAC-06`, `PAC-09` |
| Unresolved OQs Preserved | `OQ-12` (FX provider & cadence), `OQ-26` (savings formula for refund/transfer/SIP), `OQ-28` (multi-currency expense totals), `OQ-34` (reporting period & incomplete-period rule), `OQ-36` (XIRR/CAGR vs absolute returns), `OQ-37` (liabilities capture), `OQ-49` (MVP calculation catalogue) |

---

## 1. Dashboard Consistency, Partial Data & FX Rules

- **Consistent Filtering (`DASH-06`):** All dashboard endpoints accept a shared date/period query contract (`periodYm` OR `fromDate` + `toDate`, plus optional `reportingCurrency` defaulting to the user's `user_profiles.preferred_currency` — `'INR'`).
- **Explicit Availability & Freshness (`DASH-01`, `DASH-08`, `BR-05`, `AC-13`):** Every widget payload includes `dataStatus` (`AVAILABLE | PARTIAL | STALE | UNAVAILABLE | EMPTY`), `freshness` (source, `valuationAt`, `retrievedAt`, `delayClass`), and `failedSources[]`. Unavailable portfolio totals are strictly `null` (never `"0.0000"`).
- **Sourced FX Provenance (`BR-15`, `DEC-12`, `OQ-12`):** Whenever mixed currencies exist (`INR` + `USD`) and no sourced FX provider is approved/available, `fxConversion.fxStatus = "FX_UNAVAILABLE_PER_CURRENCY_ONLY"`, consolidated cross-currency totals are `null`, and per-currency subtotals are returned cleanly.
- **Fault Isolation (`BR-16`, `AC-16`):** If `portfolio-service` is disconnected or down, `/api/v1/dashboard/overview` still returns `200 OK` with live expense/cash-flow widgets and `portfolioWidget.dataStatus = "UNAVAILABLE"`.

---

## 2. Endpoint Specifications

#### 1. `GET /api/v1/dashboard/overview`
- **Purpose:** Consolidated Financial Overview combining expense cash flow, savings, portfolio summary, and net-worth headline widgets with per-source availability and freshness metadata (`DASH-01`, `DASH-02`, `DASH-08`, `PAC-05`).
- **Auth / AuthZ:** Authenticated JWT · Scoped strictly to `sub`.
- **Query Parameters:** `periodYm` (`YYYY-MM`, default current month in user TZ) OR `fromDate` + `toDate`, `reportingCurrency` (optional ISO 4217).
- **Response (`200 OK`):** `DashboardOverviewResponse` `{ dataStatus, isPartial, periodStart, periodEnd, reportingCurrency, isPeriodComplete, coverageDisclosure, cashFlowWidget, savingsWidget, portfolioWidget (totalCurrentValue nullable), netWorthWidget (completenessStatus: "PARTIAL"|"COMPLETE"), fxConversion, sourceFreshness[], failedSources[] }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 INVALID_DATE_RANGE`, `400 UNSUPPORTED_CURRENCY`, `401`, `429`, `503 SERVICE_UNAVAILABLE` *(only if ALL underlying sources fail)*.
- **Idempotency / Rate Limit:** Idempotent (Redis `ana:dash:*` cached) · `60 req/min` per user.
- **Requirements:** `DASH-01`, `DASH-02`, `DASH-06`, `DASH-08`, `BR-05`, `BR-16`, `AC-05`, `AC-06`, `AC-13`, `PAC-05`.

#### 2. `GET /api/v1/dashboard/cash-flow`
- **Purpose:** Detailed monthly/period income, expenses, refunds, transfers, investment contributions, and net cash flow derived deterministically from committed transactions (`DASH-03`, `BR-06`, `AC-05`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `periodYm` OR `fromDate` + `toDate`, `reportingCurrency`.
- **Response (`200 OK`):** `CashFlowWidgetResponse` `{ dataStatus, periodStart, periodEnd, isPeriodComplete, coverageDisclosure, reportingCurrency, fxConversion, totalsByCurrency: [{ currency, totalIncome, totalExpenses, totalRefunds, totalTransfers, totalInvestmentContributions, netCashFlow, transactionCount }], freshness }`.
- **Status & Errors:** `200`, `400`, `401`, `429`, `503`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `DASH-03`, `DASH-06`, `DASH-08`, `DEC-13`, `BR-06`, `BR-09`, `AC-05`.

#### 3. `GET /api/v1/dashboard/savings`
- **Purpose:** Period savings amount and savings rate percentage with explicit `calculationDisclosure` naming included/excluded `DEC-13` types and provisional formula ref `OQ-26` (`DASH-04`, `PAC-06`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `periodYm` OR `fromDate` + `toDate`, `reportingCurrency`.
- **Response (`200 OK`):** `SavingsWidgetResponse` `{ dataStatus, periodStart, periodEnd, reportingCurrency, savingsByCurrency: [{ currency, incomeAmount, expenseAmount, savingsAmount, savingsRatePct (nullable when income=0) }], calculationDisclosure (formulaVersion, includedTypes[], excludedTypes[], pendingRuleRef: "OQ-26", isPeriodComplete, coverageDisclosure), fxConversion, freshness }`.
- **Status & Errors:** `200`, `400`, `401`, `429`, `503`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `DASH-04`, `DASH-06`, `BR-06`, `BR-09`, `PAC-06`, `OQ-26`.

#### 4. `GET /api/v1/dashboard/trends`
- **Purpose:** Time-series income/expense/savings trends (and portfolio history trend where provider history exists — `OQ-07`) with date range, currency, and freshness metadata (`DASH-05`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `fromDate` (required), `toDate` (required, max 24 months span), `granularity` (`MONTHLY` default | `WEEKLY`), `reportingCurrency`.
- **Response (`200 OK`):** `TrendsResponse` `{ dataStatus, fromDate, toDate, granularity, reportingCurrency, cashFlowSeries: [{ periodKey, periodStart, periodEnd, isPeriodComplete, currency, income, expenses, netCashFlow }], portfolioSeries: { dataStatus, points: [{ snapshotDate, currency, currentValue }] }, fxConversion, freshness }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 INVALID_DATE_RANGE`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `DASH-05`, `DASH-06`, `DASH-08`, `OQ-07`.

#### 5. `GET /api/v1/dashboard/allocation`
- **Purpose:** Portfolio asset/instrument/sector allocation chart dataset with explicit `UNCLASSIFIED` bucket and `UNAVAILABLE` state if portfolio is disconnected (`DASH-05`, `PORT-05`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `groupBy` (`ASSET_CLASS` default | `INSTRUMENT` | `SECTOR`), `reportingCurrency`.
- **Response (`200 OK`):** `AllocationWidgetResponse` `{ dataStatus ("AVAILABLE" | "STALE" | "UNAVAILABLE"), groupBy, reportingCurrency, fxConversion, totalValue (nullable), buckets: [{ key, label, isUnclassified, currency, amount, weightPct }], freshness }`.
- **Status & Errors:** `200`, `400`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `DASH-05`, `DASH-08`, `PORT-05`, `BR-12`, `AC-13`.

#### 6. `GET /api/v1/dashboard/net-worth`
- **Purpose:** Assets, liabilities, and consolidated net-worth components with mandatory `completenessStatus` (`PARTIAL` whenever liabilities or non-connected assets are uncaptured — `DASH-07`, `BR-05`, `OQ-37`) and DB-enforced sourced FX (`BR-15`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `reportingCurrency` (optional ISO 4217).
- **Response (`200 OK`):** `NetWorthResponse` `{ dataStatus, snapshotDate, reportingCurrency, completenessStatus ("PARTIAL" | "COMPLETE"), missingCategories[] (e.g., ["LIABILITIES", "NON_CONNECTED_ASSETS"]), totalAssets (nullable), totalLiabilities (nullable), netWorthAmount (nullable when mixed currencies lack FX or sources unavailable), components: [{ componentKind ("ASSET"|"LIABILITY"), assetClass, sourceService, sourceProvider, originalMoney, convertedMoney (nullable), isStale, valuationAt, retrievedAt }], fxConversion, disclosure }`.
- **Status & Errors:** `200`, `400`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `DASH-07`, `DASH-08`, `BR-05`, `BR-15`, `DEC-12`, `OQ-12`, `OQ-37`.

#### 7. `GET /api/v1/analytics/spending-comparison`
- **Purpose:** Deterministic month-over-month (or period-over-period) spending comparison by total and category, explicitly disclosing incomplete periods and data coverage (`EXP-10`, `PAC-09`, `OQ-34`).
- **Auth / AuthZ:** Authenticated JWT · Scoped to `sub`.
- **Query Parameters:** `currentPeriodYm` (required `YYYY-MM`), `baselinePeriodYm` (optional `YYYY-MM`, defaults to prior calendar month), `currency` (optional).
- **Response (`200 OK`):** `SpendingComparisonResponse` `{ dataStatus, currentPeriod: { periodYm, periodStart, periodEnd, isPeriodComplete, coverageDisclosure }, baselinePeriod: { ... }, currencyComparisons: [{ currency, currentTotal, baselineTotal, absoluteDelta, percentageDelta (nullable if baseline=0), categoryDeltas: [{ categoryId, categoryName, currentAmount, baselineAmount, absoluteDelta, percentageDelta }] }], calculationDisclosure, freshness }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent · `60 req/min` per user.
- **Requirements:** `EXP-10`, `BR-06`, `BR-09`, `PAC-09`, `OQ-34`.

#### 8. `GET /api/v1/analytics/fx-rates`
- **Purpose:** Expose latest sourced FX conversion rate metadata (`rate`, `rateSource`, `effectiveAt`, `retrievedAt`) used by dashboard calculations — or explicitly return `fxStatus: "FX_UNAVAILABLE_PER_CURRENCY_ONLY"` while `OQ-12` remains unselected (`BR-15`, `DEC-12`).
- **Auth / AuthZ:** Authenticated JWT.
- **Query Parameters:** `baseCurrency` (required ISO 4217, e.g., `USD`), `quoteCurrency` (required ISO 4217, e.g., `INR`).
- **Response (`200 OK`):** `{ fxStatus ("CONVERTED" | "FX_UNAVAILABLE_PER_CURRENCY_ONLY"), baseCurrency, quoteCurrency, rate (nullable 8-decimal string), rateSource (nullable), effectiveAt (nullable), retrievedAt (nullable), disclosure }`.
- **Status & Errors:** `200`, `400 VALIDATION_ERROR`, `400 UNSUPPORTED_CURRENCY`, `401`, `429`.
- **Idempotency / Rate Limit:** Idempotent (Redis `ana:fx:*` cached) · `60 req/min` per user.
- **Requirements:** `DEC-12`, `BR-15`, `OQ-12`.
