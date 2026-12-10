# FinMind — Master Data Dictionary

| Field | Value |
|---|---|
| SDD Phase | Phase 2 — Database Architecture & Data Model Specifications *(No SQL migrations or Java entities in Phase 2)* |
| Status | **Proposed — Pending Product-Owner & Engineering Review** |
| Date | 10 December 2026 |
| Scope | Consolidated table-level, precision, Redis, and BRD-traceability inventory across all **8 microservices (7 PostgreSQL databases, 61 tables, 6 Redis namespaces)** *(reconciled in Phase 4 with `PF-03`/`DMD-015` and `PF-04`/`DMD-016`)* |
| Governing Standards | [Data Modeling Standards](data-modeling-standards.md) · [Cross-Service Data Ownership](cross-service-data-ownership.md) · [Data Model Decisions](data-model-decisions.md) |

> **Authoritative Detail Rule:** This master dictionary provides the consolidated cross-platform inventory and BRD traceability index. For complete column-by-column definitions, exact `CHECK` expressions, and Mermaid ER diagrams, follow the clickable service specification link in §1.

---

## 1. Executive Storage & Table Count Summary

| # | Microservice | PostgreSQL Database | Domain Tables | Messaging Tables (`outbox` + `processed`) | Total Tables | Redis Used? | Detailed Data Model |
|---:|---|---|---:|---:|---:|---|---|
| 1 | **`api-gateway`** | *None (stateless edge)* | 0 | 0 | **0** | **Yes** (`gw:*`) | [Data Ownership Architecture](../architecture/data-ownership-architecture.md) |
| 2 | **`identity-service`** | `identity_db` | 7 | 2 | **9** | **Yes** (`id:*`) | [identity-service-data-model.md](identity-service-data-model.md) |
| 3 | **`consent-service`** | `consent_audit_db` | 6 | 2 | **8** | **No** *(ACID + KMS)* | [consent-service-data-model.md](consent-service-data-model.md) |
| 4 | **`expense-service`** | `expense_db` | 7 | 2 | **9** | **No** *(ACID ledger)* | [expense-service-data-model.md](expense-service-data-model.md) |
| 5 | **`analytics-service`** | `analytics_db` | 6 | 2 | **8** | **Yes** (`ana:*`) | [analytics-service-data-model.md](analytics-service-data-model.md) |
| 6 | **`portfolio-service`** | `portfolio_db` | 7 | 2 | **9** | **Yes** (`port:*`) | [portfolio-service-data-model.md](portfolio-service-data-model.md) |
| 7 | **`news-service`** | `news_db` | 6 | 2 | **8** | **Yes** (`news:*`) | [news-service-data-model.md](news-service-data-model.md) |
| 8 | **`ai-cfo-service`** | `ai_cfo_db` | 8 | 2 | **10** | **Yes** (`ai:*`) | [ai-cfo-service-data-model.md](ai-cfo-service-data-model.md) |
| **Total** | **8 Microservices** | **7 PostgreSQL DBs** | **47** | **14** | **61** | **6 Yes / 2 No** | *Zero cross-DB FKs · Zero shared write tables* |

*(Note: `notification-service` is explicitly deferred to post-MVP `M11` per [ADR-002](../architecture/architecture-decisions.md#adr-002) and owns no MVP database.)*

---

## 2. Master Table Inventory (47 Core Domain Tables Across 7 Databases)

### 2.1 `identity_db` (`identity-service`) — 7 Domain Tables (+ 2 Messaging)

| Table | Aggregate / Role | Mutability | User-Scoped | Deletion / Retention | Key Constraints & Same-DB FKs | BRD / BR / AC / ADR / OQ Trace |
|---|---|---|---|---|---|---|
| `users` | `UserAccount` Root | Mutable (`version`) | Self (`id`) | Soft (`deleted_at`) → physical purge after `OQ-21` grace window | `PK(id)`; partial unique `LOWER(email) WHERE deleted_at IS NULL`; `CHECK(account_status IN (...))` | `IAM-01`, `IAM-06`, `BR-01`, `AC-01`, `ADR-002`, `OQ-17`, `OQ-19`, `OQ-21`, `OQ-23` |
| `user_profiles` | `UserAccount` Child (1:1) | Mutable (`version`) | Yes (`user_id` PK) | Cascade hard-delete with `users` | `PK(user_id)`; `FK → users(id) ON DELETE CASCADE`; `preferred_currency CHAR(3) DEFAULT 'INR'` | `IAM-04`, `DEC-12`, `BR-14`, `ADR-002`, `OQ-47` |
| `auth_identities` | `UserAccount` Child | Mutable | Yes (`user_id`) | Cascade hard-delete with `users` | `PK(id)`; `FK → users(id)`; `CHECK` local password vs Google OIDC; `UNIQUE(provider, provider_subject)` | `IAM-01`, `IAM-02`, `A-SEC-04`, `OQ-18` |
| `refresh_sessions` | `RefreshSession` Root | Mutable (revocation) | Yes (`user_id`) | Immediate revocation; expired pruned per `OQ-22` | `PK(id)`; `FK → users(id)`; `UNIQUE(token_hash)` (SHA-256 only); `token_family_id` replay tracking | `IAM-03`, `PAC-01`, `ADR-007`, `OQ-03` |
| `verification_tokens` | `UserAccount` Child | Append-only + `consumed_at` | Yes (`user_id`) | Single-use; expired pruned per `OQ-22` | `PK(id)`; `FK → users(id)`; `UNIQUE(token_hash)` (SHA-256 only); `CHECK(token_type IN (...))` | `IAM-01`, `IAM-05`, `PAC-03`, `OQ-17` |
| `data_rights_requests` | `DataRightsOrchestration` Root | Mutable (`version`) until complete | Yes (`user_id`) | Retained per compliance window (`OQ-21`, `OQ-22`) | `PK(id)`; `FK → users(id)`; `UNIQUE(idempotency_key)`; `CHECK(request_type IN ('EXPORT','DELETION'))` | `IAM-06`, `PAC-04`, `OQ-20`, `OQ-21` |
| `data_rights_service_tasks` | `DataRightsOrchestration` Child | Mutable per service ack | Via parent | Cascade with request | `PK(id)`; `FK → data_rights_requests(id)`; `UNIQUE(request_id, target_service)` | `IAM-06`, `PAC-04`, `ADR-005` |

### 2.2 `consent_audit_db` (`consent-service`) — 6 Domain Tables (+ 2 Messaging)

| Table | Aggregate / Role | Mutability | User-Scoped | Deletion / Retention | Key Constraints & Same-DB FKs | BRD / BR / AC / ADR / OQ Trace |
|---|---|---|---|---|---|---|
| `consent_records` | `ConsentGovernance` Root | Mutable (`version`) | Yes (`user_id`) | Never hard-deleted while history exists; marked `REVOKED` | `PK(id)`; **`CHECK (NOT (granted_scopes ? 'insights:write'))`**; partial unique active `(user_id, provider_code, purpose)` | `IAM-07`, `PORT-01`, `MCP-03`, `BR-02`, `BR-03`, `AC-07`, `ADR-008`, `DEC-14` |
| `consent_history` | `ConsentGovernance` Child | **Strictly Immutable** | Yes (`user_id`) | `REVOKE UPDATE, DELETE`; statutory retention (`OQ-21`/`22`) | `PK(id)`; `FK → consent_records(id) ON DELETE RESTRICT`; `CHECK(event_action IN (...))` | `IAM-07`, `A-SEC-14`, `AC-07`, `OQ-54` |
| `external_connections` | `ExternalConnectionVault` Root | Mutable (`version`) | Yes (`user_id`) | Marked `REVOKED` / disconnected; audit retained | `PK(id)`; `FK → consent_records(id) ON DELETE RESTRICT`; partial unique active `(user_id, provider_code)` | `PORT-01`, `PORT-08`, `MCP-02`, `MCP-06`, `MCP-07`, `BR-03`, `OQ-06` |
| `encrypted_token_secrets` | `ExternalConnectionVault` Child (1:0..1) | Rotatable | Yes (`user_id`) | **Immediate physical delete + cryptographic erasure on revoke / `IAM-06`** | `PK(connection_id)`; `FK → external_connections(id) ON DELETE CASCADE`; `CHECK(octet_length(iv) = 12)`; KMS envelope ciphertext only | `PORT-08`, `MCP-07`, `A-SEC-09`, `A-MCS-01`, `A-MCS-02`, `AC-07`, `AC-15`, `ADR-008` |
| `audit_events` | `ImmutableAuditLog` | **Strictly Immutable** | Nullable `user_id` | `REVOKE UPDATE, DELETE`; pseudonymized / retained per `OQ-21`/`22`/`54` | `PK(id)` (matches event ID); `CHECK(outcome IN ('SUCCESS','DENIED','FAILURE'))`; scrubbed `redacted_metadata` only | `A-SEC-10`, `A-MCS-07`, `AC-15`, `AC-18`, `ADR-008`, `OQ-22`, `OQ-54` |
| `oauth_auth_states` | `OAuthAuthState` *(Ephemeral PKCE — `PF-04`)* | Single-use (`consumed_at`) | Yes (`user_id`) | Pruned after 10 min TTL / hard-delete on `IAM-06` | `PK(state_hash)`; `FK → consent_records(id) CASCADE`; KMS-encrypted `code_verifier` + 12-byte IV | `PORT-01`, `MCP-02`, `ADR-005`, `DMD-016`, `OQ-06` |

### 2.3 `expense_db` (`expense-service`) — 7 Domain Tables (+ 2 Messaging)

| Table | Aggregate / Role | Mutability | User-Scoped | Deletion / Retention | Key Constraints & Same-DB FKs | BRD / BR / AC / ADR / OQ Trace |
|---|---|---|---|---|---|---|
| `categories` | `Category` Root | Mutable (`version`) | Hybrid (`NULL` iff `is_system`) | Soft (`deleted_at`) / `is_active`; hard-delete user rows on `IAM-06` | `PK(id)`; `CHECK((is_system AND user_id IS NULL) OR (NOT is_system AND user_id IS NOT NULL))`; unique name per scope | `EXP-03`, `BR-01`, `DEC-13`, `OQ-27` |
| `transactions` | `Transaction` Root | Mutable (`version`) | Yes (`user_id`) | Soft (`deleted_at`) during normal use; physical purge on `IAM-06` / `OQ-22` | `PK(id)`; `FK → categories(id) RESTRICT`; `FK → import_batches(id)`; self-`FK → transactions(id)` (`<> id`); `amount NUMERIC(19,4) > 0`; `currency CHAR(3) DEFAULT 'INR'`; `transaction_date DATE`; 5 `DEC-13` `tx_type`s | `EXP-01`, `EXP-02`, `EXP-07`, `EXP-08`, `EXP-11`, `EXP-12`, `BR-01`, `BR-06`, `BR-15`, `BR-16`, `DEC-12`, `DEC-13`, `AC-03`, `AC-05`, `AC-16`, `OQ-26`, `OQ-28`, `OQ-34` |
| `budgets` | `Budget` Root | Mutable (`version`) | Yes (`user_id`) | Soft (`deleted_at`); physical purge on `IAM-06` | `PK(id)`; optional `FK → categories(id) RESTRICT` (`NULL` = overall); `period_ym CHAR(7)`; `limit_amount NUMERIC(19,4) > 0`; partial unique per period | `EXP-09`, `ADR-002`, `DEC-12`, `OQ-33` |
| `import_batches` | `ImportBatch` Root | Mutable (`version`) | Yes (`user_id`) | Physical purge on `IAM-06`; batch summary retained per `OQ-22` | `PK(id)`; `UNIQUE(idempotency_key)`; `CHECK(file_format IN ('CSV','XLSX'))`; `CHECK(status IN (...))` | `EXP-04`, `EXP-05`, `BR-07`, `A-IMP-01`–`08`, `AC-04`, `OQ-29`, `OQ-30`, `OQ-32` |
| `import_staged_rows` | `ImportBatch` Child | Mutable during review | Yes (`user_id`) | Ephemeral TTL purge post-commit/cancel (`OQ-22`); hard-delete on `IAM-06` | `PK(id)`; `FK → import_batches(id) CASCADE`; optional `FK → transactions(id)`; `UNIQUE(import_batch_id, row_number)` | `EXP-04`, `EXP-06`, `BR-07`, `BR-08`, `AC-04`, `OQ-31` |
| `import_validation_errors` | `ImportBatch` Child | Immutable per batch | Via parent | Cascade with staged row / batch | `PK(id)`; `FK → import_staged_rows(id) CASCADE`; `FK → import_batches(id) CASCADE` | `EXP-04`, `A-IMP-04`, `A-IMP-07`, `AC-04` |
| `duplicate_match_rules` | Config Entity | Mutable | Hybrid (`NULL` = default) | Hard-delete user override on `IAM-06` | `PK(id)`; `CHECK(date_tolerance_days BETWEEN 0 AND 7)` | `EXP-06`, `BR-08`, `OQ-31` |

### 2.4 `analytics_db` (`analytics-service`) — 6 Domain Tables (+ 2 Messaging)

| Table | Aggregate / Role | Mutability | User-Scoped | Deletion / Retention | Key Constraints & Same-DB FKs | BRD / BR / AC / ADR / OQ Trace |
|---|---|---|---|---|---|---|
| `dashboard_projections` | `DashboardProjection` Root | Mutable (`version`, rebuildable) | Yes (`user_id`) | Hard-delete on `IAM-06`; invalidated on events | `PK(id)`; `UNIQUE(user_id, period_key, reporting_currency)`; explicit `expense_source_status`, `portfolio_source_status`, `is_partial` | `DASH-01`–`08`, `BR-05`, `BR-16`, `AC-13`, `PAC-05`, `ADR-005` |
| `period_financial_summaries` | `PeriodFinancialSummary` Root | Recomputable upsert | Yes (`user_id`) | Hard-delete on `IAM-06` | `PK(id)`; `FK → fx_rate_snapshots(id)`; `CHECK(period_end >= period_start)`; all 5 `DEC-13` totals `NUMERIC(19,4)`; nullable `savings_rate_pct NUMERIC(10,4)`; `formula_version`; `is_period_complete` | `DASH-03`, `DASH-04`, `EXP-10`, `BR-06`, `BR-09`, `PAC-06`, `PAC-09`, `OQ-26`, `OQ-34` |
| `net_worth_snapshots` | `NetWorthSnapshot` Root | Append-only | Yes (`user_id`) | Hard-delete on `IAM-06` | `PK(id)`; `CHECK(completeness_status IN ('PARTIAL','COMPLETE'))`; `missing_categories JSONB`; nullable `net_worth_amount` if FX missing | `DASH-05`, `DASH-07`, `BR-05`, `BR-15`, `OQ-12`, `OQ-37` |
| `net_worth_components` | `NetWorthSnapshot` Child | Append-only | Yes (`user_id`) | Cascade hard-delete with snapshot | `PK(id)`; `FK → net_worth_snapshots(id) CASCADE`; `FK → fx_rate_snapshots(id)`; **`CHECK(original_currency = reporting_currency OR converted_amount IS NULL OR fx_rate_snapshot_id IS NOT NULL)`** | `DASH-07`, `BR-05`, `BR-15`, `DEC-12`, `OQ-12`, `OQ-37` |
| `fx_rate_snapshots` | `FxRateSnapshot` Reference | **Strictly Immutable** | No (shared) | Historical FX retained for audit reproducibility | `PK(id)`; `CHECK(base_currency <> quote_currency)`; `exchange_rate NUMERIC(18,8) > 0`; `rate_source NOT NULL`; `UNIQUE(base, quote, source, effective_at)` | `DEC-12`, `BR-15`, `A-DQ-03`, `OQ-12`, `OQ-28` |
| `calculation_runs` | `CalculationRun` Audit | **Strictly Immutable** | Yes (`user_id`) | Hard-delete / anonymize on `IAM-06` (`OQ-22`) | `PK(id)`; `FK → fx_rate_snapshots(id)`; `formula_version`, `correlation_id`, `input_summary`, `output_values` | `AI-11`, `BR-09`, `AC-17`, `ADR-010`, `OQ-49` |

### 2.5 `portfolio_db` (`portfolio-service`) — 7 Domain Tables (+ 2 Messaging)

| Table | Aggregate / Role | Mutability | User-Scoped | Deletion / Retention | Key Constraints & Same-DB FKs | BRD / BR / AC / ADR / OQ Trace |
|---|---|---|---|---|---|---|
| `provider_connection_refs` | `ProviderConnectionRef` Root *(Zero Tokens)* | Mutable (`version`) | Yes (`user_id`) | Hard-delete on `IAM-06`; status=`REVOKED` immediately on `consent.revoked.v1` | `PK(id)`; `UNIQUE(external_connection_id)` (opaque ref, NO FK); `CHECK(connection_status IN (...))`; `CHECK(sync_status IN (...))` | `PORT-01`, `PORT-08`, `MCP-06`, `AC-07`, `ADR-008`, `DEC-14` |
| `provider_capabilities` | `ProviderCapabilityRegistry` | Versioned append/toggle | No (shared) | Versioned metadata | `PK(id)`; **`CHECK(is_read_only_verified = TRUE)`**; `UNIQUE(provider_code, capability_version, tool_name)` | `PORT-02`, `PORT-09`, `MCP-01`, `BR-02`, `AC-08`, `PAC-15`, `OQ-07` |
| `instruments` | `InstrumentCatalog` Root | Mutable reference | No (shared) | Shared instrument catalog | `PK(id)`; `UNIQUE(provider_code, provider_instrument_id)`; `CHECK(market_code IN ('IN','US','OTHER'))`; `CHECK(asset_type IN (...))`; `currency CHAR(3)` | `PORT-03`, `PORT-06`, `A-DQ-01`, `OQ-07`, `OQ-11` |
| `asset_classifications` | `InstrumentCatalog` Child | Mutable reference | No (shared) | Cascade with instrument | `PK(id)`; `FK → instruments(id) CASCADE`; `CHECK(classification_status IN ('CLASSIFIED','UNCLASSIFIED'))`; `UNIQUE(instrument_id, classification_scheme)` | `PORT-05`, `OQ-11` |
| `portfolio_snapshots` | `PortfolioSnapshot` Root | **Append-only** (except `is_latest` flip) | Yes (`user_id`) | Hard-delete on `IAM-06`; disconnect policy per `OQ-38` | `PK(id)`; `FK → provider_connection_refs(id) RESTRICT`; partial unique `is_latest` per `(user_id, provider_code, currency)`; nullable totals (`AC-13`); `partial_payload` | `PORT-04`, `BR-04`, `BR-12`, `A-ERR-01`, `A-ERR-04`, `AC-06`, `AC-13`, `OQ-07`, `OQ-35`, `OQ-36`, `OQ-38` |
| `holding_snapshots` | `PortfolioSnapshot` Child | **Strictly Immutable** | Yes (`user_id`) | Cascade with snapshot | `PK(id)`; `FK → portfolio_snapshots(id) CASCADE`; `FK → instruments(id) RESTRICT`; `quantity NUMERIC(20,8) >= 0`; nullable prices/costs; `UNIQUE(snapshot_id, instrument_id)` | `PORT-03`, `PORT-06`, `BR-04`, `A-DQ-02`, `AC-06`, `AC-13` |
| `market_data_points` | `InstrumentCatalog` Child | **Strictly Immutable** | No (shared) | Retention pruned per quote history policy | `PK(id)`; `FK → instruments(id) CASCADE`; `price NUMERIC(19,4) >= 0`; `CHECK(delay_class IN ('REAL_TIME','DELAYED','END_OF_DAY','UNKNOWN'))` | `PORT-07`, `BR-04`, `PAC-07`, `OQ-10` |

### 2.6 `news_db` (`news-service`) — 6 Domain Tables (+ 2 Messaging)

| Table | Aggregate / Role | Mutability | User-Scoped | Deletion / Retention | Key Constraints & Same-DB FKs | BRD / BR / AC / ADR / OQ Trace |
|---|---|---|---|---|---|---|
| `news_articles` | `NewsArticleCatalog` Root *(Metadata Only)* | Refreshable metadata | No (shared) | Purged at `expires_at` per provider licensing (`A-NMC-03`) | `PK(id)`; `UNIQUE(provider_code, provider_article_id)`; `publisher_name/published_at/source_url NOT NULL`; **`CHECK(is_untrusted_external = TRUE)`**; NO full article body column | `NEWS-01`, `NEWS-02`, `NEWS-06`–`08`, `BR-14`, `A-NMC-01`–`05`, `AC-09`, `DEC-15`, `OQ-08`, `OQ-09`, `OQ-41` |
| `article_entities` | `NewsArticleCatalog` Child | Immutable per ingest | No (shared) | Cascade with article | `PK(id)`; `FK → news_articles(id) CASCADE`; `match_score NUMERIC(10,4)`; `UNIQUE(article_id, canonical_symbol, exchange)` | `NEWS-03`, `NEWS-05`, `A-NMC-04`, `OQ-40` |
| `entity_aliases` | `EntityAliasDictionary` | Mutable reference | No (shared) | Retained reference data | `PK(id)`; `UNIQUE(alias_normalized, exchange)`; `country_code CHAR(2)` | `NEWS-03`, `NEWS-05`, `A-NMC-04`, `OQ-11` |
| `watchlists` | `UserWatchlist` Root | Mutable | Yes (`user_id`) | Soft (`deleted_at`); hard-delete on `IAM-06` | `PK(id)`; partial unique `(user_id, canonical_symbol, COALESCE(exchange,'')) WHERE deleted_at IS NULL` | `NEWS-04`, `BR-01`, `AC-02`, `OQ-39` |
| `article_bookmarks` | `UserBookmark` Root | Append/delete | Yes (`user_id`) | Hard-delete by user or `IAM-06` | `PK(id)`; `FK → news_articles(id) CASCADE`; `UNIQUE(user_id, article_id)` | `NEWS-09`, `BR-01`, `AC-02` |
| `article_relevance_matches` | `RelevanceMatch` Cache | Refreshable | Yes (`user_id`) | Hard-delete on `IAM-06`; `HOLDING_REF` cleared on `consent.revoked.v1` | `PK(id)`; `FK → news_articles(id) CASCADE`; `match_reason NOT NULL`; **`CHECK(causal_claim = FALSE)`**; `UNIQUE(user_id, article_id, match_source, matched_symbol)` | `NEWS-05`, `BR-11`, `AC-10`, `OQ-40` |

### 2.7 `ai_cfo_db` (`ai-cfo-service`) — 8 Domain Tables (+ 2 Messaging)

| Table | Aggregate / Role | Mutability | User-Scoped | Deletion / Retention | Key Constraints & Same-DB FKs | BRD / BR / AC / ADR / OQ Trace |
|---|---|---|---|---|---|---|
| `conversations` | `Conversation` Root | Mutable (`version`) | Yes (`user_id`) | Soft (`deleted_at`) + clear `derived_summary`; physical purge on `IAM-06` | `PK(id)`; `history_enabled`, `is_archived`, `derived_summary TEXT` | `AI-07`, `BR-01`, `A-MEM-04`, `AC-02`, `AC-14`, `OQ-22`, `OQ-43` |
| `chat_messages` | `Conversation` Child | Append + feedback/soft-delete | Yes (`user_id`) | Soft (`deleted_at`); physical purge on `IAM-06` | `PK(id)`; `FK → conversations(id) CASCADE`; `CHECK(role IN ('USER','ASSISTANT','CLARIFICATION','SYSTEM_ERROR'))`; `citations_json`, `freshness_metadata_json`, `fact_calc_labels_json`, `is_partial` | `AI-01`–`07`, `AI-12`–`15`, `BR-10`, `BR-12`, `BR-13`, `A-AIR-01`–`08`, `AC-11`–`15`, `OQ-48` |
| `ai_tool_executions` | `Conversation` Child | **Strictly Immutable** | Yes (`user_id`) | Physical purge on `IAM-06` / retention (`OQ-43`) | `PK(id)`; `FK → chat_messages(id) CASCADE`; `FK → conversations(id) CASCADE`; sanitized args (zero `userId`); redacted minimized result summary (`A-MEM-05`) | `AI-01`–`06`, `AI-16`, `A-MEM-05`, `A-AIQ-02`, `ADR-009`, `OQ-43` |
| `financial_memories` | `FinancialMemory` Root | Mutable (`version`) | Yes (`user_id`) | Soft (`deleted_at`) + cascade summary purge; physical purge on `IAM-06` | `PK(id)`; optional `FK → conversations(id) SET NULL`; **`CHECK(approval_status <> 'APPROVED' OR approved_by_user_at IS NOT NULL)`**; `CHECK(source_origin IN (...))` | `AI-07`, `A-MEM-01`–`05`, `AC-14`, `PAC-17`, `OQ-22`, `OQ-42` |
| `memory_consent_logs` | `FinancialMemory` Child | **Strictly Immutable** | Yes (`user_id`) | Physical purge on `IAM-06` (audit mirrored in `consent_audit_db`) | `PK(id)`; `FK → financial_memories(id) CASCADE`; `CHECK(consent_action IN (...))` | `A-MEM-02`, `A-MEM-04`, `AC-14`, `PAC-17` |
| `model_usage_records` | `ModelUsageAccounting` | **Strictly Immutable** | Yes (`user_id`) | Anonymize `user_id` on `IAM-06` if billing retention required (`OQ-22`) | `PK(id)`; optional FKs to `conversations`/`chat_messages` (`SET NULL`); `CHECK(billing_tier IN ('PAID_TIER','DEV_SYNTHETIC'))`; `estimated_cost_usd NUMERIC(12,6)` | `DEC-09`, `DEC-11`, `A-OBS-03`, `R-08`, `R-16`, `OQ-13`, `OQ-45` |
| `ai_safety_audits` | `AiSafetyAudit` | **Strictly Immutable** | Yes (`user_id`) | Anonymize `user_id` on `IAM-06` if security retention required (`OQ-22`) | `PK(id)`; optional `FK → chat_messages(id) SET NULL`; `CHECK(check_type IN (...))`; `CHECK(outcome IN ('PASSED','BLOCKED_FALLBACK','FLAGGED'))` | `AI-12`, `AI-16`, `BR-13`, `A-SEC-18`–`25`, `A-AIQ-01`–`04`, `AC-11`, `AC-15`, `OQ-44`, `OQ-46` |
| `ai_user_preferences` | `AiUserPreferences` *(Reconciled `PF-03`)* | Mutable (`version`) | Self (`user_id` PK) | Hard-delete on `IAM-06` | `PK(user_id)`; `memory_enabled BOOLEAN`, `default_history_enabled BOOLEAN` | `AI-07`, `A-MEM-04`, `AC-14`, `DMD-015`, `OQ-43` |

---

## 3. Standard Messaging Infrastructure Tables (14 Tables Across 7 Databases)

Every one of the 7 PostgreSQL databases (`identity_db`, `consent_audit_db`, `expense_db`, `analytics_db`, `portfolio_db`, `news_db`, `ai_cfo_db`) includes two identical local reliability tables (defined in [data-modeling-standards.md §4](data-modeling-standards.md#4-standard-messaging-reliability-tables-every-stateful-microservice)):

| Table | Instances | Role | Mutability | Retention | Key Constraints | Trace |
|---|---:|---|---|---|---|---|
| `outbox_events` | 7 *(1 per DB)* | Transactional Outbox ensuring atomic local DB commit + RabbitMQ publication | `PENDING → PUBLISHED / FAILED` | Prune `PUBLISHED` rows after `7 days` | `PK(id)`; `CHECK(status IN ('PENDING','PUBLISHED','FAILED'))`; partial index on `created_at WHERE status = 'PENDING'`; **zero secrets/tokens in `payload`** | `DEC-03`, `ADR-004`, `A-SEC-10`, `DMD-007` |
| `processed_events` | 7 *(1 per DB)* | Consumer Idempotency Ledger preventing duplicate RabbitMQ event side effects | **Strictly Immutable** (insert-once) | Prune rows older than `30 days` | `PK(event_id)`; stores `event_type`, `consumer_name`, `correlation_id`, `processed_at` | `DEC-03`, `ADR-004`, `A-NFR-04`, `DMD-007` |

---

## 4. Financial Precision & Temporal Standards Quick-Reference

| Value Class | PostgreSQL Type | Java Type | Standard Applied Across Databases |
|---|---|---|---|
| Monetary amounts (transactions, budgets, holdings, net worth, cash flow) | `NUMERIC(19, 4)` | `BigDecimal` | `expense_db`, `analytics_db`, `portfolio_db` — **ZERO `FLOAT`/`DOUBLE`/`REAL`** (`A-DQ-02`, `DMD-002`) |
| Instrument quantities / fractional units (MF units, US fractional shares) | `NUMERIC(20, 8)` | `BigDecimal` | `portfolio_db.holding_snapshots.quantity` (`DMD-002`) |
| Sourced FX exchange rates | `NUMERIC(18, 8)` | `BigDecimal` | `analytics_db.fx_rate_snapshots.exchange_rate` (`BR-15`, `DMD-002`) |
| Percentages, returns & entity match scores | `NUMERIC(10, 4)` | `BigDecimal` | `analytics_db`, `portfolio_db`, `news_db.article_entities.match_score` |
| Confidence scores (`0.0000`–`1.0000`) | `NUMERIC(6, 4)` | `BigDecimal` | `news_db.article_relevance_matches.confidence_score` |
| Micro-dollar LLM token cost accounting | `NUMERIC(12, 6)` | `BigDecimal` | `ai_cfo_db.model_usage_records.estimated_cost_usd` (`A-OBS-03`, `OQ-45`) |
| ISO 4217 Currency Codes | `CHAR(3)` | `String` / `Currency` | `CHECK (col ~ '^[A-Z]{3}$')`, default `'INR'` (`DEC-12`, `BR-15`) |
| Transaction calendar dates & reporting bounds | `DATE` | `LocalDate` | `expense_db`, `analytics_db` (`ADR-012`, `OQ-34`, `DMD-003`) |
| System, audit, sync, valuation, publication instants | `TIMESTAMPTZ` | `Instant` | Strictly **UTC** across all 7 DBs (`BR-14`, `DMD-003`) |

---

## 5. Consolidated Redis Key-Namespace Governance Inventory (`DEC-06`)

| Service | Namespace Prefix | Key Patterns | Explicit Justification | Authoritative? |
|---|---|---|---|---|
| `api-gateway` | `gw:*` | `gw:rl:<principal>:<route_group>`, `gw:jwks:<kid>` | Distributed edge rate limiting (`A-SEC-05`, `OQ-45`) & JWKS public-key cache | **No** (ephemeral) |
| `identity-service` | `id:*` | `id:rev:<jti>`, `id:bf:<email_hash>`, `id:vfy:<user_id>` | Immediate access-token revocation (`IAM-03`), login brute-force lockouts (`A-SEC-05`), verification resend cooldown | **No** (`identity_db` is authoritative) |
| `consent-service` | *None* | *Not permitted* | Consent & KMS token vault require strict PostgreSQL ACID consistency without cache-staleness risk | N/A |
| `expense-service` | *None* | *Not permitted* | Indexed PostgreSQL ledger meets `A-NFR-01` without stale financial totals | N/A |
| `analytics-service` | `ana:*` | `ana:dash:<user_id>:<period_key>:<currency>`, `ana:fx:<base>:<quote>` | Sub-2s p95 dashboard cache (`A-NFR-01`) + short-TTL sourced FX lookup (`BR-15`) | **No** (`analytics_db` + domain services authoritative) |
| `portfolio-service` | `port:*` | `port:stale:<user_id>:<provider_code>`, `port:sync:lock:<user_id>:<provider_code>`, `port:rl:<provider_code>` | Stale fallback during provider outages (`A-ERR-01`), sync coalescing lock, provider quota guard (`MCP-05`) | **No** (`portfolio_db` is authoritative) |
| `news-service` | `news:*` | `news:feed:<region>:<filter_hash>`, `news:search:<query_hash>` | Shared India/US feed cache protecting external API quotas (`NEWS-01`, `R-07`) | **No** (`news_db` is authoritative) |
| `ai-cfo-service` | `ai:*` | `ai:quota:msg:<user_id>:<yyyy-mm-dd>`, `ai:quota:tok:<user_id>:<yyyy-mm-dd>` | Daily per-user AI message & token cost caps protecting platform `GEMINI_API_KEY` (`DEC-11`, `OQ-45`) | **No** (`ai_cfo_db.model_usage_records` reconciles) |

---

## 6. BRD Requirement-to-Data-Model Traceability Index

| BRD Module & Requirement IDs | Owning Database | Authoritative Tables | Key Business Rules & Acceptance Criteria Enforced |
|---|---|---|---|
| **IAM (`IAM-01`–`IAM-06`)** | `identity_db` | `users`, `user_profiles`, `auth_identities`, `refresh_sessions`, `verification_tokens`, `data_rights_requests`, `data_rights_service_tasks` | `BR-01`, `BR-14`, `AC-01`, `AC-02`, `PAC-01`–`PAC-04` |
| **Consent & Audit (`IAM-07`, `PORT-01`, `PORT-08`, `MCP-02`, `MCP-03`, `MCP-07`)** | `consent_audit_db` | `consent_records`, `consent_history`, `external_connections`, `encrypted_token_secrets`, `audit_events` | `BR-01`, `BR-02`, `BR-03`, `AC-07`, `AC-15`, `AC-18` |
| **Expenses & Budgets (`EXP-01`–`EXP-10`, `EXP-12`, future `EXP-11`)** | `expense_db` | `categories`, `transactions`, `budgets`, `import_batches`, `import_staged_rows`, `import_validation_errors`, `duplicate_match_rules` | `BR-01`, `BR-06`–`09`, `BR-14`–`16`, `DEC-12`, `DEC-13`, `AC-03`–`05`, `AC-16`, `PAC-08` |
| **Dashboard & Deterministic Analytics (`DASH-01`–`DASH-08`, `EXP-10`, `AI-11`)** | `analytics_db` | `dashboard_projections`, `period_financial_summaries`, `net_worth_snapshots`, `net_worth_components`, `fx_rate_snapshots`, `calculation_runs` | `BR-04`, `BR-05`, `BR-06`, `BR-09`, `BR-14`, `BR-15`, `BR-16`, `AC-05`, `AC-13`, `AC-17`, `PAC-05`, `PAC-06`, `PAC-09` |
| **Portfolio & MCP Read-Only (`PORT-01`–`PORT-09`, `MCP-01`–`MCP-07`)** | `portfolio_db` | `provider_connection_refs`, `provider_capabilities`, `instruments`, `asset_classifications`, `portfolio_snapshots`, `holding_snapshots`, `market_data_points` | `BR-01`, `BR-02`, `BR-04`, `BR-12`, `BR-14`, `BR-15`, `AC-06`–`08`, `AC-13`, `PAC-07`, `PAC-15` |
| **Financial News (`NEWS-01`–`NEWS-09`)** | `news_db` | `news_articles`, `article_entities`, `entity_aliases`, `watchlists`, `article_bookmarks`, `article_relevance_matches` | `BR-01`, `BR-11`, `BR-14`, `AC-02`, `AC-09`, `AC-10`, `AC-12`, `PAC-10` |
| **AI CFO, Conversations & Memory (`AI-01`–`AI-07`, `AI-10`–`AI-16`)** *(Note: `AI-08`, `AI-09` are `Could`/Post-MVP per BRD §6.6)* | `ai_cfo_db` | `conversations`, `chat_messages`, `ai_tool_executions`, `financial_memories`, `memory_consent_logs`, `model_usage_records`, `ai_safety_audits` | `BR-01`, `BR-02`, `BR-09`–`13`, `AC-02`, `AC-08`, `AC-11`–`17`, `PAC-11`–`14`, `PAC-17`, `PAC-18` |
