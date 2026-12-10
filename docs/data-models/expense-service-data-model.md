# FinMind — Expense Service Data Model (`expense_db`)

| Field | Value |
|---|---|
| Owning Service | `expense-service` *(zero runtime dependency on external providers or other services — guarantees `BR-16`, `AC-16`)* |
| Database Name | `expense_db` (PostgreSQL, exclusive ownership — `DEC-05`) |
| Redis Usage | **No** — Strongly consistent ACID ledger writes & indexed PostgreSQL reads meet `A-NFR-01` without cache-invalidation risk (`ADR-005`). |
| BRD Requirements | `EXP-01`–`EXP-10`, `EXP-12`, future `EXP-11` (`M11`), `BR-01`, `BR-06`–`09`, `BR-14`, `BR-15`, `BR-16`, `A-DQ-02`–`06`, `A-IMP-01`–`08`, `AC-02`–`05`, `AC-16`, `PAC-08` |
| Linked ADRs & OQs | `ADR-002`, `ADR-005`, `ADR-012` · `OQ-12`, `OQ-20`, `OQ-22`, `OQ-26`–`OQ-34` |

---

## 1. Domain Model (DDD)

### Aggregates, Roots, Entities & Value Objects
1. **`Category` Aggregate (Root: `categories`):**
   - Represents both system-seeded default categories (`user_id IS NULL`, `is_system = TRUE` — housing, food, transport, shopping, utilities, entertainment, healthcare, other per `EXP-03`, plus default income categories pending `OQ-27`) and user-defined custom categories (`user_id IS NOT NULL`).
   - **Invariant:** A category is typed for applicable transaction flow (`EXPENSE`, `INCOME`, `TRANSFER`, `INVESTMENT`, `GENERAL`). Deleting a category with existing transactions must obey `OQ-27` (soft-deactivate vs reassign — never cascade-delete user transactions).
2. **`Transaction` Aggregate (Root: `transactions`):**
   - Authoritative financial ledger entry for a user across all **five approved transaction types (`DEC-13`)**: `INCOME`, `EXPENSE`, `TRANSFER`, `REFUND`, and `INVESTMENT_CONTRIBUTION`.
   - **Value Objects:** `Money` (`amount NUMERIC(19,4) > 0` + `currency CHAR(3)` defaulting to `'INR'`), `TransactionDate` (`DATE`, `LocalDate` semantics — `OQ-34`), `TransactionProvenance` (`source_type`, `import_batch_id`, `external_source_ref`, `dedup_fingerprint`).
   - **Relationships & Invariants:**
     - `amount` is strictly positive (`> 0`); cash-flow direction is determined solely by `tx_type` (eliminating debit/credit sign errors across bank CSV exports).
     - Optional self-referencing same-DB FK `related_transaction_id` allows linking a `REFUND` to its original `EXPENSE` or pairing internal `TRANSFER` legs (both rows must belong to the same `user_id`, enforced in domain logic).
     - `INVESTMENT_CONTRIBUTION` may store an opaque `investment_symbol_ref` (e.g., `"NIFTY50-SIP"` — never a cross-service FK to `portfolio_db`).
     - Manual edits/deletes increment `version` (optimistic locking), set `deleted_at` (soft-delete per `EXP-02`, pending `OQ-22` retention purge), and enqueue `audit.event.v1` + `expense.transactions.changed.v1` in `outbox_events` in the same ACID transaction.
3. **`Budget` Aggregate (Root: `budgets`):**
   - Consolidated inside `expense-service` (`ADR-002`) for ACID referential integrity with `categories` and zero circular dependency with `analytics-service`.
   - Represents either a monthly category budget (`category_id IS NOT NULL`) or a monthly overall spending budget (`category_id IS NULL`, `EXP-09`). Strictly informational — never moves money (`EXP-09`).
4. **`ImportBatch` Aggregate (Root: `import_batches`):**
   - **Entities:** `import_batches` (root, upload/mapping/commit state machine), `import_staged_rows` (ephemeral preview rows with parsed values & duplicate candidate reference), `import_validation_errors` (actionable field-level error messages powering downloadable rejection reports — `A-IMP-04`, `A-IMP-07`).
   - **Supporting Config:** `duplicate_match_rules` (documented, configurable duplicate-detection rules per `EXP-06`, `BR-08`, `OQ-31`).
   - **Invariants (`BR-07`, `BR-08`, `AC-04`):**
     - Preview rows in `import_staged_rows` **never** appear in `transactions` or cash-flow totals until the user explicitly confirms commit (`status` transitions `PREVIEW_READY → COMMITTED`).
     - Ambiguous `DUPLICATE_CANDIDATE` rows are **never silently discarded** (`EXP-06`); every candidate requires an explicit resolution decision (`USER_SKIPPED` or `USER_KEPT_BOTH`) before/during commit.
     - Batch commit is idempotent via `idempotency_key` (`A-NFR-04`).

---

## 2. Entity-Relationship Diagram

```mermaid
erDiagram
    categories ||--o{ transactions : "categorizes"
    categories ||--o{ budgets : "scoped to optional"
    transactions ||--o{ transactions : "links refund or transfer"
    import_batches ||--o{ transactions : "commits"
    import_batches ||--o{ import_staged_rows : "previews"
    import_staged_rows ||--o{ import_validation_errors : "reports"
    transactions ||--o{ import_staged_rows : "matched duplicate"

    categories {
        uuid id PK
        uuid user_id
        varchar name
        varchar category_type
        boolean is_system
        boolean is_active
        bigint version
        timestamptz created_at
        timestamptz updated_at
        timestamptz deleted_at
    }

    transactions {
        uuid id PK
        uuid user_id
        varchar tx_type
        numeric amount
        char_3 currency
        date transaction_date
        uuid category_id FK
        varchar merchant
        varchar note
        varchar source_type
        uuid import_batch_id FK
        uuid related_transaction_id FK
        varchar investment_symbol_ref
        char_64 dedup_fingerprint
        bigint version
        timestamptz created_at
        timestamptz updated_at
        timestamptz deleted_at
    }

    budgets {
        uuid id PK
        uuid user_id
        uuid category_id FK
        char_7 period_ym
        numeric limit_amount
        char_3 currency
        boolean rollover_enabled
        bigint version
        timestamptz created_at
        timestamptz updated_at
        timestamptz deleted_at
    }

    import_batches {
        uuid id PK
        uuid user_id
        varchar file_format
        varchar original_filename
        bigint file_size_bytes
        char_64 file_sha256
        varchar sheet_name
        jsonb column_mapping
        varchar status
        integer total_rows
        integer accepted_rows
        integer rejected_rows
        integer duplicate_rows
        uuid idempotency_key UK
        bigint version
        timestamptz created_at
        timestamptz committed_at
    }

    import_staged_rows {
        uuid id PK
        uuid import_batch_id FK
        uuid user_id
        integer row_number
        varchar row_status
        varchar resolution_action
        uuid duplicate_of_tx_id FK
        varchar parsed_tx_type
        numeric parsed_amount
        char_3 parsed_currency
        date parsed_date
        varchar parsed_category_name
        varchar parsed_merchant
        char_64 dedup_fingerprint
        jsonb raw_row_data
        timestamptz created_at
    }

    import_validation_errors {
        uuid id PK
        uuid staged_row_id FK
        uuid import_batch_id FK
        varchar field_name
        varchar error_code
        varchar error_message
        timestamptz created_at
    }

    duplicate_match_rules {
        uuid id PK
        uuid user_id
        boolean match_date
        integer date_tolerance_days
        boolean match_amount
        boolean match_merchant_normalized
        boolean is_active
        timestamptz updated_at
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

## 3. Table-by-Table Data Dictionary (`expense_db`)

### 3.1 `categories`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `user_id` | `UUID` | `NULL` (`NULL` iff `is_system = TRUE`) | System defaults shared read-only; user categories strictly scoped (`EXP-03`, `BR-01`). |
| `name` | `VARCHAR(80)` | `NOT NULL` | Display label. |
| `category_type` | `VARCHAR(24)` | `NOT NULL`, `CHECK (category_type IN ('EXPENSE','INCOME','TRANSFER','INVESTMENT','GENERAL'))` | Aligns with `DEC-13` types (`OQ-27`). |
| `is_system` | `BOOLEAN` | `NOT NULL DEFAULT FALSE`, `CHECK ((is_system = TRUE AND user_id IS NULL) OR (is_system = FALSE AND user_id IS NOT NULL))` | Enforces separation of system vs custom categories. |
| `is_active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | Safe deactivation without breaking historical transactions (`OQ-27`). |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `deleted_at` | `TIMESTAMPTZ` | `NULL` | Soft delete. |
| **Unique constraints** | `uq_categories_system_name` (`LOWER(name), category_type WHERE is_system = TRUE`), `uq_categories_user_name` (`user_id, LOWER(name), category_type WHERE is_system = FALSE AND deleted_at IS NULL`) | — | Prevents duplicate names per scope. |

### 3.2 `transactions`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `user_id` | `UUID` | `NOT NULL` | Opaque ref to `identity_db.users(id)` (`BR-01`, `A-SEC-03`). |
| `tx_type` | `VARCHAR(32)` | `NOT NULL`, `CHECK (tx_type IN ('INCOME','EXPENSE','TRANSFER','REFUND','INVESTMENT_CONTRIBUTION'))` | Approved 5-type taxonomy (`DEC-13`, `OQ-25`, `ADR-012`). |
| `amount` | `NUMERIC(19,4)` | `NOT NULL`, `CHECK (amount > 0)` | Exact positive decimal (`A-DQ-02`, `DMD-002`). |
| `currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR'`, `CHECK (currency ~ '^[A-Z]{3}$')` | ISO 4217 explicit currency (`DEC-12`, `BR-15`, `I-04`). |
| `transaction_date` | `DATE` | `NOT NULL` | Calendar date (`LocalDate` semantics — `OQ-34`, `EXP-08`). |
| `category_id` | `UUID` | `NOT NULL`, `FK → categories(id) ON DELETE RESTRICT` | Required (`EXP-01`). |
| `merchant` | `VARCHAR(160)` | `NULL` | Optional merchant/counterparty (`EXP-03`). |
| `note` | `VARCHAR(500)` | `NULL` | Optional user note (`EXP-03`; treated as untrusted text when sent to AI `A-AIR-08`). |
| `source_type` | `VARCHAR(24)` | `NOT NULL DEFAULT 'MANUAL'`, `CHECK (source_type IN ('MANUAL','CSV_IMPORT','EXCEL_IMPORT','AUTO_AGGREGATOR'))` | `AUTO_AGGREGATOR` reserved for post-MVP `EXP-11` (`M11`). |
| `import_batch_id` | `UUID` | `NULL`, `FK → import_batches(id) ON DELETE SET NULL` | Provenance link (`A-DQ-06`). |
| `related_transaction_id` | `UUID` | `NULL`, `FK → transactions(id) ON DELETE SET NULL`, `CHECK (related_transaction_id IS NULL OR related_transaction_id <> id)` | Optional link for `REFUND → EXPENSE` or paired `TRANSFER` legs (same `user_id` enforced in app). |
| `investment_symbol_ref` | `VARCHAR(64)` | `NULL` | Optional opaque ticker/fund label for `INVESTMENT_CONTRIBUTION` (NO cross-DB FK!). |
| `external_source_ref` | `VARCHAR(128)` | `NULL` | Reserved external transaction ID for future `EXP-11` deduplication. |
| `dedup_fingerprint` | `CHAR(64)` | `NULL` | SHA-256 normalized fingerprint (`user_id + date + amount + currency + normalized_merchant`) for duplicate candidate matching (`EXP-06`, `BR-08`). |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `deleted_at` | `TIMESTAMPTZ` | `NULL` | Soft delete (`EXP-02`, retention pending `OQ-22`). |

### 3.3 `budgets`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `user_id` | `UUID` | `NOT NULL` | Tenant scope (`BR-01`). |
| `category_id` | `UUID` | `NULL`, `FK → categories(id) ON DELETE RESTRICT` | `NULL` = overall monthly budget; non-null = category budget (`EXP-09`). |
| `period_ym` | `CHAR(7)` | `NOT NULL`, `CHECK (period_ym ~ '^\d{4}-(0[1-9]|1[0-2])$')` | Monthly reporting key (`EXP-09`). |
| `limit_amount` | `NUMERIC(19,4)` | `NOT NULL`, `CHECK (limit_amount > 0)` | Informational limit (`EXP-09`). |
| `currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR'`, `CHECK (currency ~ '^[A-Z]{3}$')` | ISO 4217 (`DEC-12`). |
| `rollover_enabled` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Future/pending PO confirmation (`OQ-33`). |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `deleted_at` | `TIMESTAMPTZ` | `NULL` | Soft delete. |
| **Unique constraints** | `uq_budgets_user_cat_period` (`user_id, category_id, period_ym WHERE category_id IS NOT NULL AND deleted_at IS NULL`), `uq_budgets_user_overall_period` (`user_id, period_ym WHERE category_id IS NULL AND deleted_at IS NULL`) | — | One active budget per category/month and one overall budget per month. |

### 3.4 `import_batches`, `import_staged_rows`, `import_validation_errors`, and `duplicate_match_rules`
- **`import_batches`:** `id UUID PK`, `user_id UUID NOT NULL`, `file_format VARCHAR(16) NOT NULL CHECK (IN ('CSV','XLSX'))` (`EXP-04`, progressive `EXP-05`), `original_filename VARCHAR(255) NOT NULL`, `file_size_bytes BIGINT NOT NULL CHECK (file_size_bytes > 0)` (max enforced via `OQ-29`), `file_sha256 CHAR(64) NOT NULL`, `sheet_name VARCHAR(128) NULL` (`EXP-05`), `column_mapping JSONB NOT NULL DEFAULT '{}'::jsonb`, `locale_used VARCHAR(16) NOT NULL DEFAULT 'en-IN'`, `status VARCHAR(24) NOT NULL CHECK (IN ('UPLOADED','MAPPED','PREVIEW_READY','COMMITTED','CANCELLED','FAILED'))`, `total_rows INT NOT NULL DEFAULT 0`, `accepted_rows INT NOT NULL DEFAULT 0`, `rejected_rows INT NOT NULL DEFAULT 0`, `duplicate_rows INT NOT NULL DEFAULT 0`, `idempotency_key UUID NOT NULL UNIQUE`, `version BIGINT NOT NULL DEFAULT 0`, `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`, `committed_at TIMESTAMPTZ NULL`.
- **`import_staged_rows`:** `id UUID PK`, `import_batch_id UUID NOT NULL FK → import_batches(id) ON DELETE CASCADE`, `user_id UUID NOT NULL`, `row_number INT NOT NULL CHECK (row_number > 0)`, `row_status VARCHAR(24) NOT NULL CHECK (IN ('ACCEPTED','REJECTED','DUPLICATE_CANDIDATE','COMMITTED'))`, `resolution_action VARCHAR(24) NULL CHECK (IN ('IMPORT','SKIP_DUPLICATE','KEEP_BOTH'))`, `duplicate_of_tx_id UUID NULL FK → transactions(id) ON DELETE SET NULL`, `parsed_tx_type VARCHAR(32) NULL`, `parsed_amount NUMERIC(19,4) NULL`, `parsed_currency CHAR(3) NULL`, `parsed_date DATE NULL`, `parsed_category_name VARCHAR(80) NULL`, `parsed_merchant VARCHAR(160) NULL`, `parsed_note VARCHAR(500) NULL`, `dedup_fingerprint CHAR(64) NULL`, `raw_row_data JSONB NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `UNIQUE (import_batch_id, row_number)`. *(Purged via TTL job after commit/cancellation per `OQ-22`, preserving batch summary & downloadable rejection report.)*
- **`import_validation_errors`:** `id UUID PK`, `staged_row_id UUID NOT NULL FK → import_staged_rows(id) ON DELETE CASCADE`, `import_batch_id UUID NOT NULL FK → import_batches(id) ON DELETE CASCADE`, `field_name VARCHAR(64) NOT NULL`, `error_code VARCHAR(48) NOT NULL`, `error_message VARCHAR(300) NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.
- **`duplicate_match_rules`:** `id UUID PK`, `user_id UUID NULL` (`NULL` = platform default; non-null = user override if `OQ-31` allows user configuration), `match_date BOOLEAN NOT NULL DEFAULT TRUE`, `date_tolerance_days INT NOT NULL DEFAULT 0 CHECK (date_tolerance_days BETWEEN 0 AND 7)`, `match_amount BOOLEAN NOT NULL DEFAULT TRUE`, `match_merchant_normalized BOOLEAN NOT NULL DEFAULT TRUE`, `is_active BOOLEAN NOT NULL DEFAULT TRUE`, `created_at / updated_at TIMESTAMPTZ NOT NULL`.
- **Messaging tables:** `outbox_events`, `processed_events`.

---

## 4. Query Patterns, Indexing, Performance, and Unresolved Decisions

| Index | Columns | Documented Query Pattern Served |
|---|---|---|
| `idx_tx_user_date_id` | `(user_id, transaction_date DESC, id DESC) WHERE deleted_at IS NULL` | Primary keyset-paginated transaction history & period cash-flow totals (`EXP-07`, `EXP-08`). |
| `idx_tx_user_type_date` | `(user_id, tx_type, transaction_date DESC) WHERE deleted_at IS NULL` | Type-filtered history & deterministic 5-type aggregation (`EXP-07`, `DEC-13`). |
| `idx_tx_user_cat_date` | `(user_id, category_id, transaction_date DESC) WHERE deleted_at IS NULL` | Category-filtered history & budget utilization calculation (`EXP-07`, `EXP-09`). |
| `idx_tx_user_dedup` | `(user_id, dedup_fingerprint) WHERE deleted_at IS NULL AND dedup_fingerprint IS NOT NULL` | Fast duplicate-candidate matching during CSV/Excel import preview (`EXP-06`, `BR-08`). |
| `idx_tx_user_batch` | `(user_id, import_batch_id) WHERE import_batch_id IS NOT NULL` | Audit/inspection of rows committed by a specific import batch (`A-DQ-06`). |
| `idx_budgets_user_period` | `(user_id, period_ym) WHERE deleted_at IS NULL` | Monthly budget status screen (`EXP-09`). |
| `idx_import_batches_user_created` | `(user_id, created_at DESC)` | Import history screen (`EXP-04`). |
| `idx_staged_rows_batch_status` | `(import_batch_id, row_status, row_number)` | Preview pagination & rejection report export (`A-IMP-07`). |

- **Partitioning:** Not justified for MVP (even 100K active users × 100 tx/month = ~120M rows/year; single B-tree with leading `user_id` remains fast for early years). Add hash/range partitioning only if growth exceeds operational latency budgets (`OQ-05`).
- **Unresolved Decisions (Not Silently Assumed):** `OQ-26` (exact savings formula treatment of `REFUND`, `TRANSFER`, `INVESTMENT_CONTRIBUTION`), `OQ-27` (default income categories & delete behavior), `OQ-28` (multi-currency total rules), `OQ-29`–`32` (CSV/Excel size/row limits, explicit partial-commit confirmation rule, duplicate configurability), `OQ-33` (budget rollover), `OQ-34` (reporting period calendar month vs financial year).
