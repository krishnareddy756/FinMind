# FinMind — Data Model Decisions (`DMD-001`–`DMD-016`) and Unresolved Governance Register

| Field | Value |
|---|---|
| SDD Phase | Phase 2 — Database Architecture & Data Model Specifications |
| Status | **Proposed — Pending Product-Owner, Engineering, Legal & Security Review** |
| Date | 10 December 2026 |
| Governing Inputs | [Decision Register](../decisions/decision-register.md) (`DEC-01`–`DEC-15`) · [Architecture Decisions](../architecture/architecture-decisions.md) (`ADR-001`–`ADR-014`) · [Open Questions](../requirements/open-questions.md) (`OQ-01`–`OQ-57`) |

---

## 1. Decision Summary Index

| ID | Decision Title | Status | Linked `DEC` / `ADR` / `OQ` |
|---|---|---|---|
| [DMD-001](#dmd-001) | `UUIDv7` Primary Keys & Opaque Cross-Service UUID References | **Proposed** | `DEC-05`, `ADR-005`, `A-DQ-01` |
| [DMD-002](#dmd-002) | Exact `NUMERIC` Precision/Scale Matrix & ISO 4217 `'INR'` Default | **Approved (Base) / Proposed (Scales)** | `DEC-12`, `BR-15`, `A-DQ-02`, `A-DQ-03` |
| [DMD-003](#dmd-003) | `DATE` (`LocalDate`) for Transaction Dates vs UTC `TIMESTAMPTZ` for Events | **Proposed** | `BR-14`, `A-DQ-04`, `ADR-012`, `OQ-34`, `I-09` |
| [DMD-004](#dmd-004) | `VARCHAR` + Explicit `CHECK` Constraints Over Native PostgreSQL Enums | **Proposed** | `DEC-05`, `A-TECH-06` |
| [DMD-005](#dmd-005) | Optimistic Locking (`version BIGINT`) on Mutable Aggregate Roots | **Proposed** | `ADR-005`, `EXP-02`, `IAM-07` |
| [DMD-006](#dmd-006) | Layered Mutability: Soft-Delete, Immediate Cryptographic Erasure & DB-Level Immutability | **Approved (M3 Gate 3 — 11 Dec 2026; retention durations remain Pending `OQ-21`/`OQ-22`)** | `PORT-08`, `MCP-07`, `A-SEC-09`, `A-MCS-07`, `OQ-21`, `OQ-22`, `OQ-54` |
| [DMD-007](#dmd-007) | Local Transactional Outbox (`outbox_events`) & Idempotency Ledger (`processed_events`) | **Proposed** | `DEC-03`, `ADR-004`, `A-NFR-04` |
| [DMD-008](#dmd-008) | Positive Unsigned `amount > 0`, 5 `DEC-13` Types & Same-DB Self-FK for Refunds/Transfers | **Approved (Taxonomy) / Proposed (Storage)** | `DEC-13`, `EXP-01`, `OQ-25`, `OQ-26` |
| [DMD-009](#dmd-009) | Two-Step Import Staging Isolated from Authoritative `transactions` Ledger | **Approved (BRD Rule) / Proposed (Schema)** | `EXP-04`–`06`, `BR-07`, `BR-08`, `AC-04`, `OQ-29`–`32` |
| [DMD-010](#dmd-010) | Append-Only Portfolio Snapshots, Nullable Missing Fields & DB-Enforced Read-Only Capabilities | **Approved (BRD Rules) / Proposed (Schema)** | `DEC-14`, `PORT-02`–`09`, `BR-02`, `BR-04`, `BR-12`, `AC-06`, `AC-08`, `AC-13`, `OQ-07`, `OQ-38` |
| [DMD-011](#dmd-011) | DB-Enforced Sourced FX Provenance & Explicit `PARTIAL` Net-Worth Completeness | **Approved (BRD Rules) / Proposed (Schema)** | `DEC-12`, `DASH-07`, `BR-05`, `BR-15`, `OQ-12`, `OQ-37` |
| [DMD-012](#dmd-012) | Copyright-Safe Metadata-Only News Storage, Untrusted Flag & Non-Causal Matching | **Approved (BRD Rules) / Proposed (Schema)** | `DEC-15`, `NEWS-02`, `NEWS-05`, `BR-11`, `A-NMC-02`, `A-NMC-05`, `AC-09`, `AC-10`, `OQ-08`, `OQ-09` |
| [DMD-013](#dmd-013) | DB-Enforced Explicit User Approval for Financial Memories & Redacted Tool Logs | **Proposed** | `AI-07`, `A-MEM-01`–`05`, `AC-14`, `PAC-17`, `OQ-42`, `OQ-43` |
| [DMD-014](#dmd-014) | Tenant-First Composite Indexing, Keyset Pagination & Deferred Partitioning (`> 50M` Rows) | **Proposed** | `BR-01`, `A-SEC-03`, `A-NFR-01`, `A-NFR-03`, `OQ-05` |
| [DMD-015](#dmd-015) | Per-User Global AI Memory & History Settings Table (`ai_user_preferences` — `PF-03`) | **Proposed** | `AI-07`, `A-MEM-04`, `AC-14`, `OQ-43` |
| [DMD-016](#dmd-016) | Ephemeral KMS-Encrypted OAuth 2.1 PKCE State Table (`oauth_auth_states` — `PF-04`) | **Approved (M3 Gate 2 — 11 Dec 2026; INDmoney remains Gated `DEC-14`)** | `PORT-01`, `MCP-02`, `ADR-005`, `ADR-008`, `OQ-06` |

---

## 2. Detailed Data Model Decisions (`DMD-001`–`DMD-014`)

### <a id="dmd-001"></a>DMD-001 — `UUIDv7` Primary Keys & Opaque Cross-Service UUID References
- **Status:** `Proposed`
- **Context:** FinMind spans 7 independent PostgreSQL databases (`DEC-05`). Primary keys are exposed via REST APIs and events and referenced opaquely across services without cross-database foreign keys.
- **Considered Alternatives:**
  1. PostgreSQL `BIGSERIAL` / `IDENTITY` integers (enumerable IDOR risk; poor distributed generation).
  2. Random `UUIDv4` (non-enumerable, but causes B-tree page splits and index fragmentation at high insert volumes).
  3. Time-ordered `UUIDv7` generated in application code.
- **Chosen Approach:** Use `UUID` columns with application-generated `UUIDv7` for entity PKs (and `UUIDv4` where unpredictability is required, such as opaque tokens/correlation IDs). Store external provider IDs (`provider_instrument_id`, `provider_article_id`) in separate `VARCHAR(128)` columns (`A-DQ-01`).
- **Rationale:** Combines non-enumerability (defense-in-depth for `BR-01` / `AC-02`) with sequential B-tree insert locality and deterministic keyset pagination tie-breakers.
- **Consequences:** Application layer requires a standard Java 21 `UUIDv7` generator library in Phase 4. External IDs are decoupled from internal PKs.

### <a id="dmd-002"></a>DMD-002 — Exact `NUMERIC` Precision/Scale Matrix & ISO 4217 `'INR'` Default
- **Status:** `Approved` (`DEC-12`, `A-DQ-02`) · `Proposed` (exact column scale matrix)
- **Context:** Financial transactions, mutual fund units, US fractional shares, FX conversion rates, and return percentages must never suffer IEEE-754 floating-point drift (`A-DQ-02`, `BR-15`).
- **Considered Alternatives:**
  1. Integer minor units (`BIGINT` paise/cents) — breaks on 4-decimal Indian MF NAVs, sub-cent fractional US shares, and multi-currency minor-unit variance (JPY `0` vs INR/USD `2` vs KWD `3`).
  2. `DOUBLE PRECISION` / `REAL` — strictly forbidden by `A-DQ-02`.
  3. Explicit PostgreSQL `NUMERIC(p, s)` mapped to Java `BigDecimal`.
- **Chosen Approach:** Standardize on `NUMERIC(19,4)` for money, `NUMERIC(20,8)` for instrument quantities/units, `NUMERIC(18,8)` for FX exchange rates, `NUMERIC(10,4)` for percentages/scores, `NUMERIC(6,4)` for `[0,1]` confidence scores, and `NUMERIC(12,6)` for micro-dollar LLM cost tracking, paired with `CHAR(3)` ISO 4217 uppercase currency defaulting to `'INR'`.
- **Rationale:** Guarantees deterministic exact arithmetic (`BR-09`), cleanly supports INR crores alongside sub-paise NAVs and fractional US shares, and enforces explicit currency on every monetary row (`A-DQ-03`).
- **Consequences:** All JPA mappings and REST JSON serializers must transmit monetary values as exact decimal strings/numbers (`BigDecimal`) and never coerce to `double`.

### <a id="dmd-003"></a>DMD-003 — `DATE` (`LocalDate`) for Transaction Dates vs UTC `TIMESTAMPTZ` for Events
- **Status:** `Proposed` *(resolves `I-09`; subject to `OQ-34` PO sign-off)*
- **Context:** BRD `BR-14` mandates UTC storage for timestamps, while `EXP-08` and `EXP-10` group manual and CSV transactions by calendar month (primarily `Asia/Kolkata`, UTC+05:30).
- **Considered Alternatives:**
  1. Store `transaction_date` as `TIMESTAMPTZ` at local midnight — causes `2026-11-01 00:00 IST` to become `2026-10-31 18:30 UTC`, shifting expenses into the wrong calendar month if queried in UTC or if the user changes time zones.
  2. Store `DATE` (`LocalDate` semantics) for transaction calendar dates and period bounds, and UTC `TIMESTAMPTZ` for all system, audit, valuation, sync, and news publication instants.
- **Chosen Approach:** Alternative 2 (`DATE` for `transactions.transaction_date`, `period_financial_summaries.period_start/end`, `net_worth_snapshots.snapshot_date`; UTC `TIMESTAMPTZ` everywhere else).
- **Rationale:** Eliminates cross-month UTC offset bugs while remaining 100% compliant with `BR-14` for all real-world instants.
- **Consequences:** CSV/Excel import parsers must normalize date columns into unambiguous ISO `YYYY-MM-DD` dates using the batch's configured locale (`import_batches.locale_used`).

### <a id="dmd-004"></a>DMD-004 — `VARCHAR` + Explicit `CHECK` Constraints Over Native PostgreSQL Enums
- **Status:** `Proposed`
- **Context:** Status machines (`account_status`, `tx_type`, `provider_code`, `sync_status`, `approval_status`) will evolve across milestones `M1`–`M11`.
- **Considered Alternatives:**
  1. Native `CREATE TYPE ... AS ENUM` — difficult to remove/rename values in Flyway and complicates JPA/Hibernate driver typing.
  2. Unconstrained `VARCHAR` — allows corrupt values from buggy code or manual migrations.
  3. `VARCHAR(n)` with explicit named `CHECK (col IN (...))` constraints.
- **Chosen Approach:** `VARCHAR` + explicit `CHECK` constraints across all 7 databases.
- **Rationale:** Preserves database-level domain integrity while keeping Flyway migrations simple, reversible, and safe under rolling zero-downtime ECS deployments.
- **Consequences:** Adding a new enum literal (e.g., a second portfolio provider in `consent_records.provider_code`) requires a fast metadata-only `DROP CONSTRAINT` / `ADD CONSTRAINT` Flyway migration.

### <a id="dmd-005"></a>DMD-005 — Optimistic Locking (`version BIGINT`) on Mutable Aggregate Roots
- **Status:** `Proposed`
- **Context:** Concurrent browser tabs, double-clicks, or parallel RabbitMQ event replays could overwrite edits on `users`, `user_profiles`, `consent_records`, `external_connections`, `transactions`, `budgets`, `import_batches`, `dashboard_projections`, `provider_connection_refs`, `conversations`, and `financial_memories`.
- **Considered Alternatives:**
  1. Pessimistic `SELECT ... FOR UPDATE` locks across user requests (reduces throughput and invites deadlocks).
  2. Last-write-wins without version checking (risks silent lost updates on financial transactions or consent state).
  3. `@Version` optimistic locking via `version BIGINT NOT NULL DEFAULT 0`.
- **Chosen Approach:** Add `version BIGINT NOT NULL DEFAULT 0` to all mutable aggregate roots. Append-only immutable tables omit `version` and `updated_at`.
- **Rationale:** Prevents silent lost updates with negligible overhead and maps cleanly to HTTP `409 Conflict` / `ETag` semantics in Phase 3.
- **Consequences:** Service layers must handle `OptimisticLockingFailureException` cleanly (e.g., retry projection upsert on `dashboard_projections`, return `409` on stale manual transaction edits).

### <a id="dmd-006"></a>DMD-006 — Layered Mutability: Soft-Delete, Immediate Cryptographic Erasure & DB-Level Immutability
- **Status:** **Approved (11 Dec 2026 — M3 Gate 3)** *(DB-level `REVOKE UPDATE, DELETE` on `audit_events` & `consent_history` and immediate cryptographic erasure of `encrypted_token_secrets` approved; statutory retention periods remain explicitly deferred to `OQ-21`, `OQ-22`)*
- **Context:** FinMind must simultaneously satisfy user transaction auditability (`EXP-02`), immediate OAuth token destruction on revocation (`PORT-08`, `MCP-07`, `AC-07`), tamper-resistant audit logs (`A-MCS-07`), and `IAM-06` account deletion.
- **Considered Alternatives:**
  1. Uniform soft-delete everywhere (violates `PORT-08` / `AC-07` if encrypted OAuth tokens linger).
  2. Uniform hard-delete everywhere (breaks transaction edit/delete auditability and compliance logs).
  3. Four-tier lifecycle model tailored per data class.
- **Chosen Approach:**
  - **User Ledger & Config (`transactions`, `categories`, `budgets`, `conversations`, `financial_memories`, `watchlists`):** Soft-delete (`deleted_at`) during normal operations; physical hard-delete on `IAM-06` account deletion or `OQ-22` expiry.
  - **External OAuth Tokens (`encrypted_token_secrets`):** **Immediate physical deletion + cryptographic erasure** (discard KMS-wrapped DEK and AES-256-GCM ciphertext) inside the same ACID transaction as consent revocation or `IAM-06` deletion.
  - **Compliance & Security Logs (`audit_events`, `consent_history`):** Strictly append-only with **`REVOKE UPDATE, DELETE`** at the PostgreSQL DB-role level; zero raw secrets/PII stored; pseudonymized or retained strictly per statutory `OQ-21`/`OQ-22`/`OQ-54`.
  - **External Caches & Snapshots (`portfolio_snapshots`, `news_articles`):** Governed by `OQ-38` (disconnect cleanup) and `A-NMC-03` (`expires_at` licensing TTL).
- **Rationale:** Aligns database mechanics directly with legal, security, and BRD guarantees without conflating secret destruction with compliance retention.
- **Consequences:** Phase 4 Flyway role setup scripts must provision restricted DB privileges for `consent-service`'s runtime role on `audit_events` and `consent_history`.

### <a id="dmd-007"></a>DMD-007 — Local Transactional Outbox (`outbox_events`) & Idempotency Ledger (`processed_events`)
- **Status:** `Proposed`
- **Context:** Microservices publish state changes (`expense.transactions.changed.v1`, `consent.revoked.v1`, `audit.event.v1`, `identity.user.deletion-requested.v1`) to RabbitMQ (`DEC-03`, `ADR-004`). Dual-writing to PostgreSQL and RabbitMQ without an outbox causes lost events on crash; at-least-once RabbitMQ delivery causes duplicate side effects without consumer deduplication.
- **Considered Alternatives:**
  1. Direct RabbitMQ publish inside `@Transactional` (vulnerable to dual-write inconsistency).
  2. Distributed XA / 2PC transactions (unsupported cleanly with RabbitMQ and anti-pattern for microservices).
  3. Standardized local `outbox_events` and `processed_events` tables in every stateful PostgreSQL database.
- **Chosen Approach:** Include `outbox_events` and `processed_events` in all 7 stateful databases (14 infrastructure tables total), strictly prohibiting secrets/tokens inside `outbox_events.payload`.
- **Rationale:** Guarantees atomic domain commit + event enqueue and idempotent consumption (`A-NFR-04`) with zero shared database tables (`DEC-05`).
- **Consequences:** Each service runs a lightweight outbox relay worker (or Debezium CDC later) and scheduled cleanup pruning `outbox_events` (`7d`) and `processed_events` (`30d`).

### <a id="dmd-008"></a>DMD-008 — Positive Unsigned `amount > 0`, 5 `DEC-13` Types & Same-DB Self-FK for Refunds/Transfers
- **Status:** `Approved` (`DEC-13` 5-type taxonomy) · `Proposed` (unsigned amount + self-FK representation; `OQ-26` preserved open)
- **Context:** Bank CSVs represent debits/credits inconsistently (`-500`, `(500)`, `500 DR`). Mixing signed values with `tx_type` leads to double-negation bugs in cash-flow summaries.
- **Considered Alternatives:**
  1. Signed `amount` (negative for expenses, positive for income) — ambiguous for `TRANSFER` and `REFUND` and error-prone during CSV mapping.
  2. Strictly positive `amount NUMERIC(19,4) CHECK (amount > 0)` where economic direction is determined exclusively by `tx_type IN ('INCOME','EXPENSE','TRANSFER','REFUND','INVESTMENT_CONTRIBUTION')`.
- **Chosen Approach:** Alternative 2, plus an optional same-DB self-FK `related_transaction_id → transactions(id)` (`CHECK (related_transaction_id <> id)`) for linking a `REFUND` to its original `EXPENSE` or pairing internal `TRANSFER` legs, and an opaque `investment_symbol_ref VARCHAR(64)` for `INVESTMENT_CONTRIBUTION`.
- **Rationale:** Eliminates sign ambiguity across manual entry and CSV/Excel imports while preserving clean linkage without cross-service FKs to `portfolio_db`.
- **Consequences:** Exact savings aggregation rules for `REFUND`, `TRANSFER`, and `INVESTMENT_CONTRIBUTION` remain explicitly configurable via `analytics_db.period_financial_summaries.formula_version` pending Product Owner resolution of `OQ-26`.

### <a id="dmd-009"></a>DMD-009 — Two-Step Import Staging Isolated from Authoritative `transactions` Ledger
- **Status:** `Approved` (`BR-07`, `BR-08`, `AC-04`) · `Proposed` (table split)
- **Context:** BRD `BR-07` forbids partial or unconfirmed CSV/Excel imports from polluting financial summaries, and `BR-08` forbids silently discarding ambiguous duplicates.
- **Considered Alternatives:**
  1. Insert `DRAFT` rows directly into `transactions` with a `status` flag (high risk of accidental leakage into `SUM()` queries, budgets, or AI tools if a filter is forgotten).
  2. Separate staging tables (`import_batches`, `import_staged_rows`, `import_validation_errors`) physically isolated from `transactions`.
- **Chosen Approach:** Alternative 2. Rows move into `transactions` ONLY inside a single idempotent ACID commit (`import_batches.idempotency_key`) after explicit user confirmation and duplicate resolution (`IMPORT`, `SKIP_DUPLICATE`, `KEEP_BOTH`).
- **Rationale:** Guarantees structurally that unconfirmed preview rows can never corrupt cash-flow, budget, or AI CFO totals (`AC-04`), and naturally powers downloadable row-level rejection reports (`A-IMP-07`).
- **Consequences:** Requires a scheduled TTL cleanup job for aged `import_staged_rows` once committed/cancelled (`OQ-22`), while preserving `import_batches` summary and validation errors.

### <a id="dmd-010"></a>DMD-010 — Append-Only Portfolio Snapshots, Nullable Missing Fields & DB-Enforced Read-Only Capabilities
- **Status:** `Approved` (`BR-02`, `BR-04`, `BR-12`, `AC-06`, `AC-08`, `AC-13`) · `Proposed` (schema enforcement)
- **Context:** INDmoney MCP remains gated (`DEC-14`, `OQ-06`), and M0 Spike 2 revealed an `insights:write` scope on the public metadata endpoint. Additionally, external providers may return partial payloads or omit cost basis/sector fields.
- **Considered Alternatives:**
  1. Upsert a single mutable `holdings` table per user (destroys historical trend snapshots `DASH-05` and complicates audit/stale fallback).
  2. Append-only `portfolio_snapshots` + `holding_snapshots` paired with `provider_capabilities` enforcing `CHECK (is_read_only_verified = TRUE)` and zero local OAuth tokens (`provider_connection_refs` stores opaque UUIDs only).
- **Chosen Approach:** Alternative 2, with nullable monetary/return fields (`invested_value`, `return_pct`, `average_cost`), explicit `partial_payload` + `missing_sections_json`, per-currency `is_latest` partial unique index (supporting native INR + US USD holdings without premature FX conversion), and explicit `delay_class` on `market_data_points`.
- **Rationale:** Enforces read-only safety (`BR-02`, `PORT-09`) and non-fabrication (`BR-12`, `AC-13`) at the PostgreSQL schema layer while supporting graceful partial degradation (`A-ERR-04`).
- **Consequences:** Snapshot storage grows linearly with sync frequency (`OQ-35`) and history depth (`OQ-07`); deferred monthly partitioning trigger is defined in `DMD-014`.

### <a id="dmd-011"></a>DMD-011 — DB-Enforced Sourced FX Provenance & Explicit `PARTIAL` Net-Worth Completeness
- **Status:** `Approved` (`DEC-12`, `BR-05`, `BR-15`) · `Proposed` (DB constraint)
- **Context:** Users may hold both Indian (`INR`) and US (`USD`) assets (`PORT-03`) and track expenses in `INR` or other currencies (`OQ-28`), while liabilities may not be available from initial providers (`OQ-37`) and an FX rate source is not yet selected (`OQ-12`).
- **Considered Alternatives:**
  1. Store hard-coded or implicit FX conversions in application code (violates `BR-15`).
  2. Require a foreign-key reference to immutable `fx_rate_snapshots` for every cross-currency conversion via a PostgreSQL `CHECK` constraint, and store explicit `completeness_status IN ('PARTIAL','COMPLETE')` + `missing_categories` on `net_worth_snapshots`.
- **Chosen Approach:** Alternative 2: `net_worth_components` enforces `CHECK (original_currency = reporting_currency OR converted_amount IS NULL OR fx_rate_snapshot_id IS NOT NULL)`.
- **Rationale:** Makes unsourced or fabricated FX conversion structurally impossible at the database layer. Until `OQ-12` selects an FX provider, `converted_amount` and consolidated cross-currency `net_worth_amount` stay `NULL` and FinMind displays per-currency subtotals cleanly.
- **Consequences:** `analytics-service` and frontend/AI contracts in Phase 3 must explicitly support nullable consolidated totals with per-currency breakdowns.

### <a id="dmd-012"></a>DMD-012 — Copyright-Safe Metadata-Only News Storage, Untrusted Flag & Non-Causal Matching
- **Status:** `Approved` (`NEWS-02`, `NEWS-05`, `BR-11`, `A-NMC-02`, `A-NMC-05`, `AC-09`, `AC-10`) · `Proposed` (schema enforcement)
- **Context:** Financial news providers restrict redistribution of full copyrighted article text (`A-NMC-02`, `OQ-09`), external news headlines are an indirect prompt-injection vector (`A-NMC-05`, Spike 6), and news-to-holding links must never claim price causality (`BR-11`, `AC-10`).
- **Considered Alternatives:**
  1. Cache full article HTML/body in `news_db` (violates `A-NMC-02` and provider licensing).
  2. Persist ONLY attributed metadata (`headline`, `publisher_name`, `published_at`, `source_url`) + permitted short `summary_snippet` (`VARCHAR(1000)`) + licensing `expires_at`, with DB-level `CHECK (is_untrusted_external = TRUE)` on `news_articles` and `CHECK (causal_claim = FALSE)` + `match_reason NOT NULL` on `article_relevance_matches`.
- **Chosen Approach:** Alternative 2.
- **Rationale:** Embeds copyright, prompt-injection defense, and non-causality guardrails directly into the schema regardless of whether Marketaux, GNews, or another provider is approved (`DEC-15`, `OQ-08`).
- **Consequences:** `news_db` remains lightweight and legally compliant; users click `source_url` to read full publisher stories.

### <a id="dmd-013"></a>DMD-013 — DB-Enforced Explicit User Approval for Financial Memories & Redacted Tool Logs
- **Status:** `Proposed` *(keeps `OQ-42` and `OQ-43` explicitly open)*
- **Context:** BRD `A-MEM-02` / `PAC-17` mandate that persistent financial memory contains ONLY facts explicitly approved by the user, `A-MEM-03` mandates live tool data always supersedes memory, and `A-MEM-05` prohibits copying raw financial dumps into long-lived memory.
- **Considered Alternatives:**
  1. Auto-save inferred facts from chat into `financial_memories` and rely on application code to filter them.
  2. Enforce `CHECK (approval_status <> 'APPROVED' OR approved_by_user_at IS NOT NULL)` in PostgreSQL, support both `USER_MANUAL` and `AI_PROPOSED_USER_APPROVED` origins (`OQ-42`), log every consent change in immutable `memory_consent_logs`, and persist only minimized/redacted summaries in `ai_tool_executions.redacted_result_summary`.
- **Chosen Approach:** Alternative 2, with a dedicated partial index `idx_fin_mem_user_approved` scoped strictly to `WHERE approval_status = 'APPROVED' AND deleted_at IS NULL`.
- **Rationale:** Makes unapproved AI memory injection structurally impossible and minimizes sensitive financial data footprint in `ai_cfo_db` (`A-MEM-05`, `I-11`) while staying ready for whichever UX option the PO selects for `OQ-42` and `OQ-43`.
- **Consequences:** Deleting a conversation or memory item must execute cascade cleanup of `conversations.derived_summary` (`A-MEM-04`) and log `CASCADE_SUMMARY_PURGED` in `memory_consent_logs`.

### <a id="dmd-014"></a>DMD-014 — Tenant-First Composite Indexing, Keyset Pagination & Deferred Partitioning (`> 50M` Rows)
- **Status:** `Proposed`
- **Context:** Every user query must enforce tenant isolation (`BR-01`, `A-SEC-03`) and meet `A-NFR-01` latency budgets without over-engineering premature database partitioning in MVP.
- **Considered Alternatives:**
  1. Partition all time-series tables from day one (adds Flyway migration, unique-index, and partition-maintenance complexity before scale requires it).
  2. Use `OFFSET` pagination on high-volume ledgers/feeds (degrades linearly at deep pages).
  3. Lead every user-owned composite index with `user_id`, use keyset pagination `(sort_col DESC, id DESC)` on high-volume feeds, and defer monthly range partitioning strictly until documented growth triggers (`> 50M` rows or archival partition-drop need).
- **Chosen Approach:** Alternative 3, with every index explicitly mapped to a documented query pattern in the per-service data models. Candidate future partition targets: `consent_audit_db.audit_events`, `portfolio_db.holding_snapshots`/`market_data_points`, and `ai_cfo_db.chat_messages`/`ai_tool_executions`/`model_usage_records`.
- **Rationale:** Delivers predictable sub-second user-scoped lookups while avoiding speculative operational complexity during MVP (`M1`–`M9`).
- **Consequences:** Phase 3 REST APIs for transactions, news feeds, chat transcripts, and audit logs should specify cursor/keyset pagination parameters rather than unbounded `OFFSET`.

### <a id="dmd-015"></a>DMD-015 — Per-User Global AI Memory & History Settings Table (`ai_user_preferences` — `PF-03`)
- **Status:** `Proposed` *(preserves `OQ-43` for Product-Owner sign-off on history opt-out UX)*
- **Context:** Phase 3 preflight (`PF-03`) noted that `ai_cfo_db` supported per-item `financial_memories.approval_status = 'DISABLED'` and per-conversation `history_enabled`, but lacked a persisted user-level global toggle backing `A-MEM-04` (`GET/PATCH /api/v1/ai/memory/settings`).
- **Considered Alternatives:** (1) Store AI flags inside `identity_db.user_profiles` (violates domain cohesion & couples `identity-service` to AI features). (2) Add a focused `ai_user_preferences` table (`user_id PK`) inside `ai_cfo_db`.
- **Chosen Approach:** Alternative 2 (`ai_user_preferences` inside `ai_cfo_db`, lazy-initialized with defaults `memory_enabled = TRUE`, `default_history_enabled = TRUE`, optimistic lock `version`, hard-deleted on `IAM-06`).
- **Rationale:** Keeps AI preference ownership strictly inside `ai-cfo-service` without modifying `identity_db`.
- **Consequences:** Adds 1 table to `ai_cfo_db` (`9 → 10` tables).

### <a id="dmd-016"></a>DMD-016 — Ephemeral KMS-Encrypted OAuth 2.1 PKCE State Table (`oauth_auth_states` — `PF-04`)
- **Status:** `Proposed` *(INDmoney OAuth remains gated under `DEC-14` / `OQ-06`)*
- **Context:** Phase 3 preflight (`PF-04`) noted that `consent-service` intentionally excludes Redis (`ADR-005`) yet requires short-lived (~10 min) single-use binding of OAuth 2.1 PKCE `state` + `code_verifier` to `(user_id, consent_record_id)` between `/initiate` and `/callback`.
- **Considered Alternatives:** (1) Add Redis to `consent-service` (breaks `ADR-005` strict ACID/no-Redis boundary). (2) Stateless encrypted browser cookie (vulnerable to replay without a server-side consumed-state ledger). (3) Ephemeral `oauth_auth_states` table in `consent_audit_db` storing SHA-256 `state_hash` + KMS envelope-encrypted `code_verifier` + `consumed_at` + hourly TTL prune.
- **Chosen Approach:** Alternative 3.
- **Rationale:** Guarantees single-use CSRF/PKCE protection and zero plaintext verifier storage while preserving `consent-service`'s Redis-free PostgreSQL+KMS boundary.
- **Consequences:** Adds 1 small ephemeral table to `consent_audit_db` (`7 → 8` tables); hourly scheduled job prunes expired/consumed rows.

---

## 3. Explicitly Unresolved Decisions (Not Silently Assumed in Phase 2)

Every unresolved Product, Legal, Security, Financial, or External-Provider decision from [docs/requirements/open-questions.md](../requirements/open-questions.md) is preserved **unassumed**; tables include flexible columns/versioning so schemas will not require destructive rework once approved:

| Open Question(s) | Unresolved Decision | Owning Approver(s) | Exact Schema / Phase 4 Flyway Impact |
|---|---|---|---|
| **`OQ-03`, `OQ-17`, `OQ-18`, `OQ-19`** | Refresh/access token TTLs, password policy & lockout thresholds, Google OIDC linking UX, unverified-email access restrictions | Security + Product | Configures TTL constants, lockout rules, and app-level gates on `identity_db.users`, `auth_identities`, `refresh_sessions`, `verification_tokens`. |
| **`OQ-06`, `OQ-07`, `OQ-10`, `OQ-11`, `OQ-35`, `OQ-36`, `OQ-37`, `OQ-38`** (`DEC-14`) | INDmoney commercial multi-tenant ToS, live `tools/list` exposed fields & history depth, non-held watchlist market data source, sector classification source, sync cadence & stale threshold, XIRR/CAGR vs absolute return formula, liabilities capture source, post-disconnect snapshot retention vs deletion | Product + Legal + Engineering | Populates `portfolio_db.provider_capabilities`, determines whether `portfolio_snapshots` are hard-deleted on `consent.revoked.v1` (`OQ-38`), and confirms whether manual liability tables are needed in `expense_db` or `analytics_db` (`OQ-37`). |
| **`OQ-08`, `OQ-09`, `OQ-39`, `OQ-40`, `OQ-41`** (`DEC-15`) | News provider commercial approval (Marketaux vs GNews) & `BR-03` consent scope, permitted snippet length & cache TTL (`expires_at`), `NEWS-04` priority, minimum entity `match_score`, "breaking" news age rule | Product + Legal + Engineering | Sets `news_db.news_articles.expires_at` TTL policy, `summary_snippet` truncation rule, and `article_relevance_matches` scoring threshold. |
| **`OQ-12`, `OQ-28`** | Sourced FX rate provider & refresh cadence; multi-currency expense/portfolio aggregation rules | Product + Engineering | Supplies `analytics_db.fx_rate_snapshots.rate_source`; governs whether non-INR `transactions` convert dynamically or group per currency. |
| **`OQ-20`, `OQ-21`, `OQ-22`, `OQ-23`, `OQ-54`** | `IAM-06` export format (JSON vs CSV bundle), account deletion grace period vs immediate hard-delete, statutory retention schedule per data class (transactions, chats, snapshots, backups, audit logs), platform ToS version, user-visible audit log scope | Legal + Security + Product | Governs `identity_db.data_rights_requests.export_format`, scheduled purge timers across all 7 DBs, and `consent_audit_db.audit_events` anonymization vs retention rules. |
| **`OQ-26`, `OQ-27`, `OQ-29`–`34`** | Exact `DASH-04` savings formula treatment of `REFUND`, `TRANSFER`, and `INVESTMENT_CONTRIBUTION`; default income categories & category deletion policy; CSV/Excel file/row limits, explicit partial-commit confirmation rule, duplicate rule configurability; budget rollover (`rollover_enabled`); calendar month vs Indian financial year & incomplete-period threshold | Product | Sets `period_financial_summaries.formula_version`, seeds default `categories`, enforces `import_batches` size limits, and controls `budgets.rollover_enabled` & `duplicate_match_rules`. |
| **`OQ-13`, `OQ-42`–`OQ-46`, `OQ-48`, `OQ-49`** | Exact Gemini model ID, memory approval UX (`USER_MANUAL` vs `AI_PROPOSED_USER_APPROVED`), conversation opt-out & tool-output retention depth (`OQ-43`), AI quality evaluation thresholds, per-user daily token/message quotas (`Redis ai:quota:*`), legal financial-advice boundary & disclaimers, streaming/feedback UI, final MVP calculation catalogue | Product + Legal + Security | Governs `ai_cfo_db.financial_memories.source_origin`, `conversations.history_enabled`, `ai_tool_executions.redacted_result_summary` retention, `chat_messages.user_feedback`, and `analytics_db.calculation_runs.calculation_type`. |

---

## 4. Phase 2 Architectural & Data Integrity Validation Checklist

| Validation Rule | Verification Result | Evidence |
|---|---|---|
| Every entity has a single clear owning microservice & DB | **PASS** | 61 tables cleanly partitioned across 7 exclusive PostgreSQL DBs (`api-gateway` = 0 DB tables); mapped in [data-dictionary.md](data-dictionary.md). |
| Zero cross-service foreign keys exist | **PASS** | All `FK →` constraints target tables strictly inside the same database; cross-service links use opaque `UUID`s or canonical strings ([cross-service-data-ownership.md](cross-service-data-ownership.md)). |
| Zero shared write tables exist | **PASS** | Each microservice owns exclusive tables, Flyway history, and least-privilege PostgreSQL role ([data-modeling-standards.md](data-modeling-standards.md)). |
| User-owned records enforce tenant isolation (`BR-01`) | **PASS** | Every user-owned table carries `user_id NOT NULL` as the leading column of primary query composite indexes (`DMD-014`). |
| Financial amounts use exact fixed-precision decimal types (`A-DQ-02`) | **PASS** | Zero `FLOAT`, `DOUBLE`, or `REAL` columns anywhere; standardized `NUMERIC(19,4)` / `NUMERIC(20,8)` / `NUMERIC(18,8)` (`DMD-002`). |
| Currency represented consistently (`DEC-12`, `BR-15`) | **PASS** | `CHAR(3)` ISO 4217 uppercase with `'INR'` default + DB-level `fx_rate_snapshot_id` provenance check on cross-currency conversions (`DMD-011`). |
| Historical records and immutable audit requirements addressed | **PASS** | Append-only `portfolio_snapshots`, `holding_snapshots`, `fx_rate_snapshots`, `calculation_runs`, `ai_tool_executions`, `model_usage_records`, `ai_safety_audits`, plus DB-role `REVOKE UPDATE, DELETE` on `audit_events` & `consent_history` (`DMD-006`). |
| Consent revocation (`AC-07`) and account deletion (`IAM-06`) supported | **PASS** | Atomic revocation + token purge in `consent_audit_db` + `consent.revoked.v1` fan-out; 7-DB `IAM-06` export/deletion saga mapped end-to-end in [cross-service-data-ownership.md §4](cross-service-data-ownership.md#4-iam-06-account-deletion-and-data-export-impact-map-across-all-7-databases). |
| No sensitive external tokens stored in plaintext (`A-SEC-09`, `AC-15`) | **PASS** | Sole token storage is KMS AES-256-GCM envelope-encrypted `consent_audit_db.encrypted_token_secrets`; zero tokens in `portfolio_db`, `ai_cfo_db`, Redis, or `outbox_events`. |
| Every proposed index supports a documented query pattern | **PASS** | All indexes across all 7 service data models are explicitly paired with their BRD query pattern; speculative partitioning deferred (`DMD-014`). |
| Data models are consistent with Phase 1 architecture | **PASS** | 100% aligned with the 8-service topology (`ADR-002`), selective Redis policy (`ADR-005` — NO Redis on `consent-service` and `expense-service`), KMS boundary (`ADR-008`), and AI boundaries (`ADR-009`, `ADR-010`). |
| Scope restrictions respected (Zero code/SQL/OpenAPI) | **PASS** | Specification markdown only under `docs/data-models/`; zero Java entities, repositories, Flyway SQL files, OpenAPI specs, or frontend files created. |
