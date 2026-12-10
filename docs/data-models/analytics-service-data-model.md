# FinMind — Analytics Service Data Model (`analytics_db`)

| Field | Value |
|---|---|
| Owning Service | `analytics-service` |
| Database Name | `analytics_db` (PostgreSQL, exclusive ownership — `DEC-05`) |
| Redis Usage | **Yes** — `ana:dash:<user_id>:<period_key>:<currency>` (short TTL dashboard read cache for `A-NFR-01` p95 < 2s target, invalidated on `expense.transactions.changed.v1`, `portfolio.snapshot.updated.v1`, `consent.revoked.v1`), `ana:fx:<base>:<quote>` (sourced FX rate cache) |
| BRD Requirements | `DASH-01`–`DASH-08`, `EXP-10`, `PORT-04`, `PORT-05`, `AI-11`, `BR-04`, `BR-05`, `BR-06`, `BR-09`, `BR-14`, `BR-15`, `BR-16`, `AC-05`, `AC-06`, `AC-13`, `AC-17`, `PAC-05`, `PAC-06`, `PAC-09` |
| Linked ADRs & OQs | `ADR-002`, `ADR-005`, `ADR-010`, `ADR-012` · `OQ-12`, `OQ-26`, `OQ-28`, `OQ-34`, `OQ-36`, `OQ-37`, `OQ-49` |

---

## 1. Domain Model (DDD)

### Aggregates, Roots, Entities & Value Objects
1. **`DashboardProjection` Aggregate (Root: `dashboard_projections`):**
   - Materialized, eventually consistent user-scoped overview cache backing `DASH-01`–`DASH-08`, rebuilt asynchronously from RabbitMQ events (`expense.transactions.changed.v1`, `portfolio.snapshot.updated.v1`, `consent.revoked.v1`) or refreshed on demand over REST.
   - **Invariant:** Every projection stores explicit per-source availability (`expense_source_status`, `portfolio_source_status`) and exact `as_of` / `freshness` timestamps (`DASH-08`) so stale or disconnected sources are never disguised as current or zero (`BR-05`, `AC-13`).
2. **`PeriodFinancialSummary` Aggregate (Root: `period_financial_summaries`):**
   - Stores deterministic cash-flow, savings, savings-rate, and month-over-month comparison snapshots per `(user_id, period_start, period_end, reporting_currency)` (`DASH-03`, `DASH-04`, `EXP-10`).
   - **Invariants:**
     - Stores `is_period_complete` and `coverage_disclosure` (`EXP-10`, `PAC-09`) so mid-month comparisons explicitly disclose incomplete coverage.
     - Explicitly records `formula_version` and `excluded_types_json` (`DASH-04`, `PAC-06`) so any future PO change to `OQ-26` (e.g., refund/transfer/SIP rules) never corrupts historical comparability.
3. **`NetWorthSnapshot` Aggregate (Root: `net_worth_snapshots` + Child: `net_worth_components`):**
   - Models assets, liabilities, and consolidated net worth (`DASH-07`, `BR-05`).
   - **Invariants:**
     - `completeness_status` MUST be `'PARTIAL'` whenever any asset or liability category is disconnected or uncaptured (`BR-05`, `AS-02`, `OQ-37`).
     - Every foreign-currency component (e.g., US stocks in `USD` consolidated to `INR`) MUST link to a persisted `fx_rate_snapshots(id)` (`BR-15`). If no sourced FX rate exists (`OQ-12`), `converted_amount` remains `NULL` and UI/AI render separate per-currency subtotals!
4. **`FxRateSnapshot` (Immutable Reference Entity: `fx_rate_snapshots`):**
   - Stores sourced exchange rates (`BR-15`, `DEC-12`) with mandatory `rate_source`, `effective_at`, and `retrieved_at`. **Provider remains unselected (`OQ-12`)**; schema guarantees provenance cannot be bypassed once a provider is approved.
5. **`CalculationRun` (Immutable Audit/Trace Entity: `calculation_runs`):**
   - Records deterministic backend calculation invocations (`AI-11`, `BR-09`, `AC-17`) with `formula_version`, inputs digest, currency, `fx_rate_snapshot_id`, and exact decimal outputs for auditability and AI evaluation verification.

### Non-Duplication Rule
- `analytics_db` **never** duplicates full transaction ledgers (`expense_db`) or raw holding rows (`portfolio_db`); it stores ONLY aggregated period summaries, net-worth component rollups, sourced FX rates, and freshness metadata.

---

## 2. Entity-Relationship Diagram

```mermaid
erDiagram
    fx_rate_snapshots ||--o{ period_financial_summaries : "converts with provenance"
    fx_rate_snapshots ||--o{ net_worth_components : "converts with provenance"
    fx_rate_snapshots ||--o{ calculation_runs : "references rate"
    net_worth_snapshots ||--o{ net_worth_components : "composed of"

    dashboard_projections {
        uuid id PK
        uuid user_id
        varchar period_key
        char_3 reporting_currency
        varchar expense_source_status
        varchar portfolio_source_status
        boolean is_partial
        jsonb widget_payload
        timestamptz expense_as_of
        timestamptz portfolio_as_of
        bigint version
        timestamptz updated_at
    }

    period_financial_summaries {
        uuid id PK
        uuid user_id
        date period_start
        date period_end
        char_3 reporting_currency
        numeric total_income
        numeric total_expenses
        numeric total_refunds
        numeric total_transfers
        numeric total_investments
        numeric net_cash_flow
        numeric savings_amount
        numeric savings_rate_pct
        boolean is_period_complete
        varchar formula_version
        jsonb excluded_types_json
        uuid fx_rate_snapshot_id FK
        timestamptz computed_at
    }

    net_worth_snapshots {
        uuid id PK
        uuid user_id
        date snapshot_date
        char_3 reporting_currency
        varchar completeness_status
        jsonb missing_categories
        numeric total_assets
        numeric total_liabilities
        numeric net_worth_amount
        timestamptz computed_at
        timestamptz created_at
    }

    net_worth_components {
        uuid id PK
        uuid snapshot_id FK
        uuid user_id
        varchar component_kind
        varchar asset_class
        varchar source_service
        varchar source_provider
        char_3 original_currency
        numeric original_amount
        char_3 reporting_currency
        numeric converted_amount
        uuid fx_rate_snapshot_id FK
        boolean is_stale
        timestamptz valuation_at
        timestamptz retrieved_at
    }

    fx_rate_snapshots {
        uuid id PK
        char_3 base_currency
        char_3 quote_currency
        numeric exchange_rate
        varchar rate_source
        timestamptz effective_at
        timestamptz retrieved_at
        timestamptz created_at
    }

    calculation_runs {
        uuid id PK
        uuid user_id
        varchar calculation_type
        varchar formula_version
        uuid correlation_id
        date period_start
        date period_end
        char_3 currency
        uuid fx_rate_snapshot_id FK
        jsonb input_summary
        jsonb output_values
        timestamptz created_at
    }

    outbox_events {
        uuid id PK
        varchar event_type
        varchar status
        timestamptz created_at
    }

    processed_events {
        uuid event_id PK
        varchar consumer_name
        timestamptz processed_at
    }
```

---

## 3. Table-by-Table Data Dictionary (`analytics_db`)

### 3.1 `dashboard_projections`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `user_id` | `UUID` | `NOT NULL` | Tenant scope (`BR-01`). |
| `period_key` | `VARCHAR(32)` | `NOT NULL` | E.g., `2026-11`, `LAST_30D`, `FY_2026_27` (`DASH-06`, `OQ-34`). |
| `reporting_currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR'`, `CHECK (reporting_currency ~ '^[A-Z]{3}$')` | `DEC-12`. |
| `expense_source_status` | `VARCHAR(24)` | `NOT NULL`, `CHECK (IN ('AVAILABLE','EMPTY','UNAVAILABLE'))` | `DASH-01`. |
| `portfolio_source_status` | `VARCHAR(24)` | `NOT NULL`, `CHECK (IN ('AVAILABLE','STALE','DISCONNECTED','UNAVAILABLE'))` | `DASH-08`, `A-ERR-01`. |
| `is_partial` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | Explicit partial indicator (`BR-05`). |
| `widget_payload` | `JSONB` | `NOT NULL` | Pre-assembled read projection (non-authoritative cache). |
| `expense_as_of` / `portfolio_as_of` | `TIMESTAMPTZ` | `NULL` | Source freshness timestamps (`DASH-08`). |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| **Unique constraint** | `uq_dash_proj_user_period_curr` | `(user_id, period_key, reporting_currency)` | One active projection per user/filter/currency. |

### 3.2 `period_financial_summaries`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `user_id` | `UUID` | `NOT NULL` | Tenant scope. |
| `period_start` / `period_end` | `DATE` | `NOT NULL`, `CHECK (period_end >= period_start)` | `LocalDate` reporting bounds (`EXP-08`, `OQ-34`). |
| `reporting_currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR'`, `CHECK (reporting_currency ~ '^[A-Z]{3}$')` | `DEC-12`. |
| `total_income`, `total_expenses`, `total_refunds`, `total_transfers`, `total_investments` | `NUMERIC(19,4)` | `NOT NULL DEFAULT 0` | All 5 `DEC-13` types preserved explicitly. |
| `net_cash_flow` / `savings_amount` | `NUMERIC(19,4)` | `NOT NULL` | Deterministic backend totals (`BR-09`, `DASH-03`, `DASH-04`). |
| `savings_rate_pct` | `NUMERIC(10,4)` | `NULL` | `NULL` when `total_income = 0` (avoids divide-by-zero fabrication). |
| `is_period_complete` | `BOOLEAN` | `NOT NULL` | Explicit incomplete-period disclosure (`EXP-10`, `PAC-09`). |
| `coverage_disclosure` | `VARCHAR(255)` | `NULL` | E.g., `"Partial month through 2026-12-10"`. |
| `formula_version` | `VARCHAR(32)` | `NOT NULL` | Tracks exact calculation formula (`OQ-26`, `OQ-49`). |
| `excluded_types_json` | `JSONB` | `NOT NULL` | Explicitly documents excluded categories/types (`DASH-04`, `PAC-06`). |
| `fx_rate_snapshot_id` | `UUID` | `NULL`, `FK → fx_rate_snapshots(id)` | Non-null iff multi-currency conversion occurred (`BR-15`, `OQ-28`). |
| `computed_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| **Unique constraint** | `uq_period_summary_user_range` | `(user_id, period_start, period_end, reporting_currency, formula_version)` | Idempotent recomputation. |

### 3.3 `net_worth_snapshots` & `net_worth_components`
- **`net_worth_snapshots`:** `id UUID PK`, `user_id UUID NOT NULL`, `snapshot_date DATE NOT NULL`, `reporting_currency CHAR(3) NOT NULL DEFAULT 'INR'`, `completeness_status VARCHAR(16) NOT NULL CHECK (IN ('PARTIAL','COMPLETE'))` (`BR-05`), `missing_categories JSONB NOT NULL` (e.g., `["LIABILITIES","NON_CONNECTED_ASSETS"]`), `total_assets NUMERIC(19,4) NULL`, `total_liabilities NUMERIC(19,4) NULL`, `net_worth_amount NUMERIC(19,4) NULL` *(null if mixed currencies lack sourced FX!)*, `computed_at TIMESTAMPTZ NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.
- **`net_worth_components`:** `id UUID PK`, `snapshot_id UUID NOT NULL FK → net_worth_snapshots(id) ON DELETE CASCADE`, `user_id UUID NOT NULL`, `component_kind VARCHAR(16) NOT NULL CHECK (IN ('ASSET','LIABILITY'))`, `asset_class VARCHAR(48) NOT NULL`, `source_service VARCHAR(48) NOT NULL`, `source_provider VARCHAR(64) NULL`, `original_currency CHAR(3) NOT NULL`, `original_amount NUMERIC(19,4) NOT NULL`, `reporting_currency CHAR(3) NOT NULL`, `converted_amount NUMERIC(19,4) NULL`, `fx_rate_snapshot_id UUID NULL FK → fx_rate_snapshots(id)`, `CHECK (original_currency = reporting_currency OR converted_amount IS NULL OR fx_rate_snapshot_id IS NOT NULL)` *(enforces `BR-15` at DB constraint level!)*, `is_stale BOOLEAN NOT NULL DEFAULT FALSE`, `valuation_at TIMESTAMPTZ NULL`, `retrieved_at TIMESTAMPTZ NOT NULL`.

### 3.4 `fx_rate_snapshots` & `calculation_runs`
- **`fx_rate_snapshots`:** `id UUID PK`, `base_currency CHAR(3) NOT NULL CHECK (base_currency ~ '^[A-Z]{3}$')`, `quote_currency CHAR(3) NOT NULL CHECK (quote_currency ~ '^[A-Z]{3}$')`, `CHECK (base_currency <> quote_currency)`, `exchange_rate NUMERIC(18,8) NOT NULL CHECK (exchange_rate > 0)`, `rate_source VARCHAR(64) NOT NULL` *(mandatory provenance `BR-15`)*, `effective_at TIMESTAMPTZ NOT NULL`, `retrieved_at TIMESTAMPTZ NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `UNIQUE (base_currency, quote_currency, rate_source, effective_at)`.
- **`calculation_runs`:** `id UUID PK`, `user_id UUID NOT NULL`, `calculation_type VARCHAR(48) NOT NULL` (`SAVINGS_RATE`, `CASH_FLOW`, `MOM_COMPARISON`, `PORTFOLIO_ALLOCATION`, `PORTFOLIO_RETURNS` — `OQ-49`), `formula_version VARCHAR(32) NOT NULL`, `correlation_id UUID NOT NULL`, `period_start DATE NULL`, `period_end DATE NULL`, `currency CHAR(3) NOT NULL`, `fx_rate_snapshot_id UUID NULL FK → fx_rate_snapshots(id)`, `input_summary JSONB NOT NULL`, `output_values JSONB NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.
- **Messaging tables:** `outbox_events`, `processed_events`.

---

## 4. Query Patterns, Indexing, and Unresolved Decisions

| Index | Columns | Documented Query Pattern Served |
|---|---|---|
| `idx_period_summary_user_dates` | `(user_id, period_start DESC, period_end DESC)` | Dashboard trends & month-over-month comparison (`DASH-05`, `EXP-10`). |
| `idx_nw_snapshots_user_date` | `(user_id, snapshot_date DESC, computed_at DESC)` | Latest Net Worth widget & historical trend chart (`DASH-05`, `DASH-07`). |
| `idx_nw_components_snapshot` | `(snapshot_id, component_kind)` | Asset vs liability breakdown rendering (`DASH-07`). |
| `idx_fx_rates_pair_effective` | `(base_currency, quote_currency, effective_at DESC)` | Latest sourced FX lookup for INR/USD conversion (`BR-15`). |
| `idx_calc_runs_user_created` | `(user_id, created_at DESC)` | AI calculation audit & correlation debugging (`AC-17`). |

- **Unresolved Decisions (Flagged, Not Assumed):** `OQ-12` (FX rate provider & refresh frequency), `OQ-26` (exact savings exclusion/netting formula for `refund`/`transfer`/`investment_contribution`), `OQ-34` (incomplete-period detection & financial-year support), `OQ-36` (XIRR/CAGR vs absolute returns), `OQ-37` (liability capture source), `OQ-49` (final MVP deterministic calculation catalogue).
