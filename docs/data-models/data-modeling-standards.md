# FinMind — Database Architecture and Data Modeling Standards

| Field | Value |
|---|---|
| SDD Phase | Phase 2 — Database Architecture & Data Model Specifications *(No SQL migrations or Java entities in Phase 2)* |
| Status | **Proposed — Pending Product-Owner & Engineering Review** |
| Date | 10 December 2026 |
| Governing Inputs | Phase 1 [Data Ownership Architecture](../architecture/data-ownership-architecture.md), [Security Architecture](../architecture/security-architecture.md), [Architecture Decisions](../architecture/architecture-decisions.md) (`ADR-005`, `ADR-008`, `ADR-012`) |

---

## 1. Architectural Ownership Principles

1. **Strict Database-per-Service (`DEC-05`, `ADR-005`):** Each of the 7 stateful microservices owns one exclusive PostgreSQL database, one least-privilege DB role, and its own Flyway migration history (`api-gateway` owns no PostgreSQL database).
2. **Zero Cross-Service Foreign Keys:** Foreign key constraints are permitted **strictly within the same PostgreSQL database**. References to entities in other microservices (e.g., `user_id`, `consent_record_id`, `instrument_id`) are stored as immutable opaque `UUID` or canonical string references validated via REST/events.
3. **Zero Shared Write Tables:** No table may be written to or read directly by more than one microservice.
4. **No Premature SQL / Code:** Every service specification provides exact PostgreSQL types, constraints, and indexes at specification level so Flyway migrations and JPA entities can be authored deterministically in Phase 4+.

---

## 2. Standard PostgreSQL Data Types and Precision Rules

### 2.1 Primary Keys and Identifiers (`DMD-001`)
- **Primary Keys:** `UUID` (`UUIDv7` time-ordered generation recommended in application layer for B-tree insert locality and non-enumerable external IDs; `UUIDv4` acceptable for tokens/correlation IDs).
- **External / Provider Identifiers:** `VARCHAR(128)` stored alongside canonical internal `UUID` (`A-DQ-01`) so upstream provider changes never corrupt internal keys.

### 2.2 Financial Data Integrity Types (`DEC-12`, `BR-15`, `A-DQ-02`, `A-DQ-03`, `DMD-002`)

| Data Category | PostgreSQL Type | Java Type | Constraint / Semantics |
|---|---|---|---|
| **Monetary Amounts** *(transactions, budgets, holdings value, cost basis, P&L, cash flow, net worth)* | `NUMERIC(19, 4)` | `BigDecimal` | Exact fixed-precision decimal — **NEVER `REAL`, `DOUBLE PRECISION`, or `FLOAT`**. Stores up to `999,999,999,999,999.9999` (safely covers INR crores, sub-paise/NAV math, and USD cents without rounding drift). Display formatting rounds `HALF_UP` to currency minor units. |
| **Instrument Quantities / Units** *(Indian MF units, fractional US shares, gold grams)* | `NUMERIC(20, 8)` | `BigDecimal` | Supports Indian mutual fund units (3–4 decimals) and fractional US equity shares (up to 8 decimals). |
| **FX Exchange Rates** | `NUMERIC(18, 8)` | `BigDecimal` | Paired strictly with `base_currency`, `quote_currency`, `rate_source`, and `effective_at` (`BR-15`). |
| **Percentages & Return Rates** *(allocation %, savings rate, absolute return %, XIRR)* | `NUMERIC(10, 4)` | `BigDecimal` | Stored as percentage points (e.g., `59.8600` = `59.86%`) or ratio explicitly documented per column. |
| **Currency Codes** | `CHAR(3)` | `String` / `Currency` | Mandatory ISO 4217 uppercase (`CHECK (currency ~ '^[A-Z]{3}$')`), default `'INR'` (`DEC-12`). |

### 2.3 Date and Time Standards (`BR-14`, `A-DQ-04`, `OQ-34`, `DMD-003`)
- **System, Audit, Valuation, Sync & Publication Instants:** `TIMESTAMPTZ NOT NULL` — stored strictly in **UTC** and formatted in the user's profile `time_zone` (`IAM-04`) at presentation.
- **Transaction Calendar Dates & Reporting Period Bounds:** `DATE NOT NULL` (`LocalDate` semantics — `ADR-012`, `OQ-34`) so a transaction recorded on `2026-11-30` in `Asia/Kolkata` never shifts into December or October across UTC offsets.
- **Period Keys:** Normalized `CHAR(7)` (`YYYY-MM`, `CHECK (period_ym ~ '^\d{4}-(0[1-9]|1[0-2])$')`) paired with `period_start DATE` and `period_end DATE` where custom ranges apply (`DASH-06`).

### 2.4 Enumerations, Booleans, and Structured JSON
- **Enumerations:** `VARCHAR(32)` or `VARCHAR(64)` with explicit `CHECK (col IN (...))` constraints (preferred over PostgreSQL native `CREATE TYPE ... AS ENUM` to keep Flyway forward/backward schema migrations simple and lock-free — `DMD-004`).
- **JSON Metadata:** `JSONB` used **strictly** for semi-structured non-relational metadata (e.g., CSV column-mapping config, provider capability schema, redacted AI citations, audit metadata). Core financial fields, foreign keys, and tenant `user_id` are **never** buried inside `JSONB`.

---

## 3. Naming, Constraint, Locking, and Lifecycle Conventions

### 3.1 Naming Conventions
- Tables: `snake_case` plural nouns (e.g., `transactions`, `portfolio_snapshots`).
- Columns: `snake_case` (e.g., `user_id`, `valuation_at`, `created_at`).
- Constraints & Indexes:
  - Primary Key: `pk_<table>`
  - Foreign Key (same DB only): `fk_<table>_<referenced_table>`
  - Unique: `uq_<table>_<col1>_<col2>`
  - Check: `ck_<table>_<rule>`
  - Index: `idx_<table>_<col1>_<col2>`

### 3.2 Standard Audit & Optimistic Locking Columns
- **Mutable Entities:** `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`, and `version BIGINT NOT NULL DEFAULT 0` (`@Version` optimistic locking on aggregate roots to prevent lost updates on concurrent edits/imports/consents — `DMD-005`).
- **Immutable Append-Only Entities** (`audit_events`, `consent_history`, `portfolio_snapshots`, `holding_snapshots`, `ai_tool_executions`, `model_usage_records`, `ai_safety_audits`, `memory_consent_logs`): `created_at TIMESTAMPTZ NOT NULL` only (no `updated_at`, no `version`).

### 3.3 Mutability, Soft-Delete, Cryptographic Erasure, and Retention (`DMD-006`)

| Data Class | Mutability | Deletion / Retention Mechanism | Open Governance Dependency |
|---|---|---|---|
| **User Financial Ledger & Config** (`transactions`, `categories`, `budgets`, `conversations`, `financial_memories`) | Mutable | Soft-delete via `deleted_at TIMESTAMPTZ NULL` during normal usage (auditability `EXP-02`), followed by **physical purge** on `IAM-06` account deletion or retention expiry. | Exact retention window & grace period: `OQ-21`, `OQ-22`, `OQ-43`. |
| **External OAuth Tokens** (`encrypted_token_secrets`) | Rotatable | **Immediate physical deletion + cryptographic erasure** (discard DEK/ciphertext) on `consent.revoked.v1` or `IAM-06` account deletion (`PORT-08`, `MCP-07`). Never soft-deleted in readable form. | — |
| **Compliance & Security Audit Logs** (`audit_events`, `consent_history`, `ai_safety_audits`) | **Strictly Immutable (Append-Only)** | `REVOKE UPDATE, DELETE` from application DB role; scrubbed of raw PII/secrets before insert (`A-SEC-10`). On `IAM-06` deletion, subject identifiers are pseudonymized/retained strictly as required by law. | Statutory retention duration: `OQ-21`, `OQ-22`, `OQ-54`. |
| **External Snapshots & News Cache** (`portfolio_snapshots`, `news_articles`) | Append-only / Refreshable | Purged or retained per provider disconnect policy (`OQ-38`) and news licensing TTL (`A-NMC-03`). | Disconnect cleanup & history depth: `OQ-07`, `OQ-38`. |

---

## 4. Standard Messaging Reliability Tables (Every Stateful Microservice)

Per Phase 1 [Communication Architecture](../architecture/communication-architecture.md), every stateful service that publishes or consumes RabbitMQ events maintains two local infrastructure tables inside its own PostgreSQL database (zero shared broker tables):

1. **`outbox_events`** (Transactional Outbox — guarantees atomic DB commit + RabbitMQ publish):
   - `id UUID PK`, `aggregate_type VARCHAR(64) NOT NULL`, `aggregate_id UUID NOT NULL`, `event_type VARCHAR(128) NOT NULL`, `routing_key VARCHAR(128) NOT NULL`, `schema_version VARCHAR(16) NOT NULL`, `correlation_id UUID NOT NULL`, `user_id UUID NULL`, `payload JSONB NOT NULL` *(zero secrets/tokens)*, `status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','PUBLISHED','FAILED'))`, `retry_count INT NOT NULL DEFAULT 0`, `created_at TIMESTAMPTZ NOT NULL`, `published_at TIMESTAMPTZ NULL`.
   - Partial index: `idx_outbox_events_pending (created_at) WHERE status = 'PENDING'` (supports outbox relay polling).
2. **`processed_events`** (Consumer Idempotency Ledger — `A-NFR-04`):
   - `event_id UUID PK`, `event_type VARCHAR(128) NOT NULL`, `consumer_name VARCHAR(64) NOT NULL`, `correlation_id UUID NOT NULL`, `processed_at TIMESTAMPTZ NOT NULL`.
   - Retention: Prune rows older than `30 days` (well beyond RabbitMQ retry/DLQ window).

---

## 5. Security, Tenant Isolation, Indexing, and Partitioning Standards

1. **Tenant-First Composite Indexing (`BR-01`, `A-SEC-03`):** Every user-owned table indexes `user_id` as the **leading column** of its primary query indexes (e.g., `(user_id, transaction_date DESC)`, `(user_id, created_at DESC)`) so every scoped query touches only that user's index slice and avoids full-table scans.
2. **No Speculative Indexes:** Every index defined in Phases 2 service data models is explicitly tied to a documented query pattern.
3. **Pagination Standard (`A-NFR-03`):**
   - High-volume time-ordered feeds (`transactions`, `news_articles`, `chat_messages`, `audit_events`) support **keyset (cursor) pagination** on `(sort_column DESC, id DESC)` to avoid deep `OFFSET` degradation, with offset pagination permitted only for bounded small lists (e.g., categories, watchlists, holdings).
4. **No Speculative Partitioning:** All MVP tables start unpartitioned. Monthly range partitioning on timestamp columns is explicitly deferred to documented growth triggers (> `50M` rows or retention-drop efficiency) strictly for `audit_events`, `portfolio_snapshots`/`holding_snapshots`, and `chat_messages`/`ai_tool_executions`.
5. **Redis Key-Prefix Governance (`DEC-06`):** Every service permitted to use Redis isolates its keys under a strict namespace prefix (`gw:*`, `id:*`, `ana:*`, `port:*`, `news:*`, `ai:*`), sets mandatory explicit `TTL`s on every key, and stores **zero plaintext secrets or authoritative ledger data**.
6. **Mermaid ER Notation Note:** In Mermaid `erDiagram` blocks across `docs/data-models/`, simplified type tokens (e.g., `uuid`, `numeric`, `char_3`, `timestamptz`) are used for parser compatibility; the accompanying **Table-by-Table Data Dictionary** is always authoritative for exact PostgreSQL precision, scale, and `CHECK` constraints.
