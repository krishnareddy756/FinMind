# FinMind — Portfolio Service Data Model (`portfolio_db`)

| Field | Value |
|---|---|
| Owning Service | `portfolio-service` *(strictly read-only; ZERO execution/trade tables or fields — `BR-02`, `PORT-09`, `AC-08`)* |
| Database Name | `portfolio_db` (PostgreSQL, exclusive ownership — `DEC-05`) |
| Redis Usage | **Yes** — `port:stale:<user_id>:<provider_code>` (stale snapshot fallback on provider outage `A-ERR-01`), `port:sync:lock:<user_id>:<provider_code>` (in-flight sync coalescing lock), `port:rl:<provider_code>` (provider quota guard `MCP-05`) |
| External Provider Gate | **GATED (`DEC-14`)** — INDmoney MCP is unapproved pending commercial multi-tenant ToS & live `tools/list` (`OQ-06`, `OQ-07`) |
| BRD Requirements | `PORT-01`–`PORT-09`, `MCP-01`–`MCP-07`, `BR-01`, `BR-02`, `BR-04`, `BR-12`, `BR-14`, `BR-15`, `A-DQ-01`–`05`, `A-ERR-01`, `A-ERR-04`, `AC-06`–`08`, `PAC-07`, `PAC-15` |
| Linked ADRs & OQs | `ADR-002`, `ADR-005`, `ADR-011`, `ADR-012`, `ADR-013` · `OQ-06`, `OQ-07`, `OQ-10`, `OQ-11`, `OQ-35`, `OQ-36`, `OQ-37`, `OQ-38` |

---

## 1. Domain Model (DDD)

### Aggregates, Roots, Entities & Value Objects
1. **`ProviderConnectionRef` Aggregate (Root: `provider_connection_refs`):**
   - Stores **reference metadata ONLY** (`external_connection_id`, `consent_record_id` as opaque `UUID`s owned by `consent-service`) plus local synchronization/freshness state (`sync_status`, `last_successful_sync_at`, `stale_after_at`, `last_sync_error_code`).
   - **Hard Security Invariant:** **ZERO OAuth access tokens, refresh tokens, passwords, or KMS keys are ever stored in `portfolio_db`.** Tokens are fetched strictly on demand in memory from `consent-service` (`ADR-008`).
2. **`ProviderCapabilityRegistry` (Entity: `provider_capabilities`):**
   - Versioned capability map (`MCP-01`, `PORT-02`, `PAC-15`) listing discovered read-only tools, supported asset types, and supported fields per provider.
   - **Hard Safety Invariant (`BR-02`, `PORT-09`):** `is_read_only_verified = TRUE` enforced by `CHECK` constraint; no write/trade/order tool can be persisted as enabled.
3. **`InstrumentCatalog` Aggregate (Root: `instruments` + Child: `asset_classifications`, `market_data_points`):**
   - Canonical investment instrument identity preserving original provider IDs (`provider_instrument_id`) alongside normalized `ticker`, `isin`, `exchange`, `market` (`IN`/`US`), `asset_type`, and `currency` (`A-DQ-01`).
   - `asset_classifications` enforces `PORT-05`: unknown sector/industry classifications are explicitly stored as `classification_status = 'UNCLASSIFIED'` (never guessed or fabricated).
   - `market_data_points` enforces `PORT-07` / `PAC-07`: every quote carries mandatory `delay_class` (`REAL_TIME`, `DELAYED`, `END_OF_DAY`, `UNKNOWN`), `source_provider`, `as_of_at`, and `retrieved_at`.
4. **`PortfolioSnapshot` Aggregate (Root: `portfolio_snapshots` + Child: `holding_snapshots`):**
   - **Append-only historical snapshots** (`BR-04`, `AC-06`): each sync creates a new immutable snapshot rather than overwriting history, preserving `valuation_at`, `retrieved_at`, `source_provider`, `partial_payload` flag (`A-ERR-04`), `missing_sections_json`, and `return_method` (`PORT-04`, `OQ-36`).
   - **Invariants (`BR-12`, `AC-13`):**
     - Unavailable fields (`invested_value`, `return_pct`, `sector`) remain `NULL` — never coerced to `0`.
     - Disconnected users have no active snapshot returned as `0.00`; API/AI receives explicit `UNAVAILABLE` (`totalValue = null`).
     - On `consent.revoked.v1`, `provider_connection_refs.connection_status` transitions immediately to `REVOKED` (stopping all syncs — `AC-07`), and historical snapshots are purged or retained strictly per `OQ-38`.

---

## 2. Entity-Relationship Diagram

```mermaid
erDiagram
    provider_connection_refs ||--o{ portfolio_snapshots : "syncs"
    portfolio_snapshots ||--o{ holding_snapshots : "contains"
    instruments ||--o{ holding_snapshots : "held in"
    instruments ||--o{ asset_classifications : "classified by"
    instruments ||--o{ market_data_points : "priced by"

    provider_connection_refs {
        uuid id PK
        uuid user_id
        uuid external_connection_id UK
        uuid consent_record_id
        varchar provider_code
        varchar connection_status
        varchar sync_status
        timestamptz last_sync_attempt_at
        timestamptz last_successful_sync_at
        timestamptz stale_after_at
        varchar last_error_code
        bigint version
        timestamptz updated_at
    }

    provider_capabilities {
        uuid id PK
        varchar provider_code
        varchar capability_version
        varchar tool_name
        boolean is_read_only_verified
        boolean is_enabled
        jsonb supported_asset_types
        jsonb exposed_fields_schema
        timestamptz discovered_at
    }

    instruments {
        uuid id PK
        varchar provider_code
        varchar provider_instrument_id
        varchar canonical_symbol
        varchar isin
        varchar exchange
        varchar market_code
        varchar asset_type
        varchar instrument_name
        char_3 currency
        timestamptz created_at
        timestamptz updated_at
    }

    asset_classifications {
        uuid id PK
        uuid instrument_id FK
        varchar classification_scheme
        varchar classification_status
        varchar sector
        varchar industry
        varchar market_cap_bucket
        varchar source_provider
        timestamptz updated_at
    }

    portfolio_snapshots {
        uuid id PK
        uuid user_id
        uuid connection_ref_id FK
        varchar provider_code
        boolean is_latest
        varchar freshness_status
        boolean partial_payload
        jsonb missing_sections_json
        char_3 currency
        numeric invested_value
        numeric current_value
        numeric unrealized_pnl
        numeric return_pct
        varchar return_method
        timestamptz valuation_at
        timestamptz retrieved_at
        timestamptz created_at
    }

    holding_snapshots {
        uuid id PK
        uuid snapshot_id FK
        uuid user_id
        uuid instrument_id FK
        numeric quantity
        numeric average_cost
        numeric invested_value
        numeric current_price
        numeric current_value
        numeric unrealized_pnl
        numeric return_pct
        char_3 currency
        boolean is_sip_active
        timestamptz valuation_at
        timestamptz created_at
    }

    market_data_points {
        uuid id PK
        uuid instrument_id FK
        varchar source_provider
        numeric price
        char_3 currency
        varchar delay_class
        timestamptz as_of_at
        timestamptz retrieved_at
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

## 3. Table-by-Table Data Dictionary (`portfolio_db`)

### 3.1 `provider_connection_refs` *(Reference-Only Projection — Zero Tokens)*
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | Local surrogate ID. |
| `user_id` | `UUID` | `NOT NULL` | Tenant scope (`BR-01`). |
| `external_connection_id` | `UUID` | `NOT NULL`, `UNIQUE` | Opaque reference to `consent_audit_db.external_connections(id)` (NO cross-DB FK!). |
| `consent_record_id` | `UUID` | `NOT NULL` | Opaque reference to `consent_audit_db.consent_records(id)`. |
| `provider_code` | `VARCHAR(48)` | `NOT NULL` | E.g., `'INDMONEY_MCP'` (`DEC-14` gated). |
| `connection_status` | `VARCHAR(24)` | `NOT NULL`, `CHECK (IN ('CONNECTED','EXPIRED','REVOKED','ERROR'))` | Synced from `consent.granted.v1` / `consent.revoked.v1` (`MCP-06`, `AC-07`). |
| `sync_status` | `VARCHAR(24)` | `NOT NULL DEFAULT 'IDLE'`, `CHECK (IN ('IDLE','SYNCING','SUCCEEDED','PARTIAL','FAILED'))` | Surfaces live sync state (`MCP-06`). |
| `last_sync_attempt_at` / `last_successful_sync_at` / `stale_after_at` | `TIMESTAMPTZ` | `NULL` | Drives explicit stale indicator (`A-ERR-01`, `OQ-35`). |
| `last_error_code` | `VARCHAR(64)` | `NULL` | Sanitized error code. |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |

### 3.2 `provider_capabilities`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `provider_code` | `VARCHAR(48)` | `NOT NULL` | — |
| `capability_version` | `VARCHAR(32)` | `NOT NULL` | Versioned capability matrix (`MCP-01`, `PAC-15`). |
| `tool_name` | `VARCHAR(96)` | `NOT NULL` | Allowlisted MCP tool name. |
| `is_read_only_verified` | `BOOLEAN` | `NOT NULL`, `CHECK (is_read_only_verified = TRUE)` | DB-enforced read-only invariant (`BR-02`, `PORT-09`, `AC-08`). |
| `is_enabled` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Must be explicitly enabled after capability review. |
| `supported_asset_types` / `exposed_fields_schema` | `JSONB` | `NOT NULL` | Exact discovered schema & supported asset categories (`PORT-02`, `PORT-03`). |
| `discovered_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC (`UNIQUE (provider_code, capability_version, tool_name)`). |

### 3.3 `instruments` & `asset_classifications`
- **`instruments`:** `id UUID PK`, `provider_code VARCHAR(48) NOT NULL`, `provider_instrument_id VARCHAR(128) NOT NULL` (`A-DQ-01`), `canonical_symbol VARCHAR(64) NULL`, `isin VARCHAR(16) NULL`, `exchange VARCHAR(24) NULL` (`NSE`, `BSE`, `NYSE`, `NASDAQ`), `market_code VARCHAR(8) NOT NULL CHECK (IN ('IN','US','OTHER'))`, `asset_type VARCHAR(32) NOT NULL CHECK (IN ('INDIAN_EQUITY','US_EQUITY','MUTUAL_FUND','ETF','GOLD','DEBT_FIXED_INCOME','EPF_NPS','OTHER'))`, `instrument_name VARCHAR(200) NOT NULL`, `currency CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$')`, `created_at / updated_at TIMESTAMPTZ NOT NULL`, `UNIQUE (provider_code, provider_instrument_id)`.
- **`asset_classifications`:** `id UUID PK`, `instrument_id UUID NOT NULL FK → instruments(id) ON DELETE CASCADE`, `classification_scheme VARCHAR(32) NOT NULL DEFAULT 'PROVIDER_DEFAULT'`, `classification_status VARCHAR(16) NOT NULL CHECK (IN ('CLASSIFIED','UNCLASSIFIED'))` (`PORT-05`), `sector VARCHAR(80) NULL`, `industry VARCHAR(120) NULL`, `market_cap_bucket VARCHAR(24) NULL`, `source_provider VARCHAR(64) NOT NULL`, `created_at / updated_at TIMESTAMPTZ NOT NULL`, `UNIQUE (instrument_id, classification_scheme)`.

### 3.4 `portfolio_snapshots` & `holding_snapshots` *(Append-Only Immutable Snapshots)*
- **`portfolio_snapshots`:** `id UUID PK`, `user_id UUID NOT NULL`, `connection_ref_id UUID NOT NULL FK → provider_connection_refs(id) ON DELETE RESTRICT`, `provider_code VARCHAR(48) NOT NULL`, `is_latest BOOLEAN NOT NULL DEFAULT FALSE`, `freshness_status VARCHAR(16) NOT NULL CHECK (IN ('FRESH','STALE','PARTIAL'))`, `partial_payload BOOLEAN NOT NULL DEFAULT FALSE`, `missing_sections_json JSONB NOT NULL DEFAULT '[]'::jsonb` (`A-ERR-04`), `currency CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$')`, `invested_value NUMERIC(19,4) NULL`, `current_value NUMERIC(19,4) NULL`, `unrealized_pnl NUMERIC(19,4) NULL`, `return_pct NUMERIC(10,4) NULL`, `return_method VARCHAR(32) NULL CHECK (return_method IS NULL OR return_method IN ('PROVIDER_SUPPLIED','ABSOLUTE_PCT','XIRR','CAGR'))` (`PORT-04`, `OQ-36`), `valuation_at TIMESTAMPTZ NULL`, `retrieved_at TIMESTAMPTZ NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`. Partial unique index `uq_port_snap_latest (user_id, provider_code, currency) WHERE is_latest = TRUE`. *(Note: separate currency snapshots supported cleanly for mixed INR/USD portfolios without forcing premature FX conversion!)*
- **`holding_snapshots`:** `id UUID PK`, `snapshot_id UUID NOT NULL FK → portfolio_snapshots(id) ON DELETE CASCADE`, `user_id UUID NOT NULL`, `instrument_id UUID NOT NULL FK → instruments(id) ON DELETE RESTRICT`, `quantity NUMERIC(20,8) NOT NULL CHECK (quantity >= 0)` (supports MF units & fractional US shares), `average_cost NUMERIC(19,4) NULL`, `invested_value NUMERIC(19,4) NULL`, `current_price NUMERIC(19,4) NULL`, `current_value NUMERIC(19,4) NULL`, `unrealized_pnl NUMERIC(19,4) NULL`, `return_pct NUMERIC(10,4) NULL`, `currency CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$')`, `is_sip_active BOOLEAN NULL` (`PORT-03`), `valuation_at TIMESTAMPTZ NULL`, `created_at TIMESTAMPTZ NOT NULL`, `UNIQUE (snapshot_id, instrument_id)`.

### 3.5 `market_data_points`
- `id UUID PK`, `instrument_id UUID NOT NULL FK → instruments(id) ON DELETE CASCADE`, `source_provider VARCHAR(64) NOT NULL`, `price NUMERIC(19,4) NOT NULL CHECK (price >= 0)`, `currency CHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$')`, `delay_class VARCHAR(16) NOT NULL CHECK (IN ('REAL_TIME','DELAYED','END_OF_DAY','UNKNOWN'))` (`PORT-07`, `PAC-07`), `as_of_at TIMESTAMPTZ NOT NULL`, `retrieved_at TIMESTAMPTZ NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.
- **Messaging tables:** `outbox_events`, `processed_events`.

---

## 4. Query Patterns, Indexing, Performance, and Unresolved Decisions

| Index | Columns | Documented Query Pattern Served |
|---|---|---|
| `idx_conn_ref_user_provider` | `(user_id, provider_code)` | Connection status check & sync trigger (`PORT-01`, `MCP-06`). |
| `idx_port_snap_user_latest` | `(user_id, retrieved_at DESC) WHERE is_latest = TRUE` | Fast Portfolio Summary & Dashboard widget (`PORT-04`, `DASH-02`). |
| `idx_port_snap_user_history` | `(user_id, valuation_at DESC)` | Portfolio trend charts (`DASH-05`, subject to `OQ-07` history depth). |
| `idx_hold_snap_user_snap` | `(user_id, snapshot_id)` | Holding list, search/filter & symbol extraction for `news-service` (`PORT-06`, `NEWS-05`). |
| `idx_instruments_symbol_exch` | `(canonical_symbol, exchange)` | Cross-domain ticker normalization (`OQ-11`). |
| `idx_mkt_data_inst_asof` | `(instrument_id, as_of_at DESC)` | Latest quote + delay classification (`PORT-07`). |

- **Partitioning Trigger:** Unpartitioned in MVP; add monthly range partitioning on `holding_snapshots.created_at` / `market_data_points.as_of_at` if daily snapshot history exceeds `50M` rows (`OQ-07`, `OQ-22`).
- **Unresolved Decisions:** `OQ-06` (INDmoney commercial multi-tenant ToS & `/register`), `OQ-07` (exact exposed fields & history depth), `OQ-10` (market data source for non-held watchlist instruments), `OQ-11` (sector classification source), `OQ-35` (refresh cadence & stale threshold), `OQ-36` (return calculation method), `OQ-38` (post-disconnect snapshot deletion vs retention).
