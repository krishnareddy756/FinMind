# FinMind — Database & Flyway Migration Implementation Strategy

| Field | Value |
|---|---|
| SDD Phase | Phase 4 — Implementation Blueprint *(Strategy only — ZERO `.sql` migration files generated yet)* |
| Database Stack | PostgreSQL `16-alpine` (local & Testcontainers; RDS PostgreSQL 16 in AWS) · JDBC `42.7.14` · Flyway `12.11.0` (`flyway-database-postgresql`) · Hibernate `7.4.15.Final` |
| Scope | All **7** exclusive PostgreSQL databases / **61** tables (`47` domain + `14` messaging, reconciled with `PF-03`/`DMD-015` and `PF-04`/`DMD-016`) |
| Governing Decisions | [DEC-05](../decisions/decision-register.md#dec-05), [ADR-005](../architecture/architecture-decisions.md#adr-005), [Data Modeling Standards](../data-models/data-modeling-standards.md), [DMD-001..016](../data-models/data-model-decisions.md) |

---

## 1. Flyway Ownership & Zero-Cross-DB Rules

1. **Exclusive Service Ownership:** Each of the 7 stateful services owns its migration directory strictly at `services/<svc>/src/main/resources/db/migration/` and its own `flyway_schema_history` table inside its dedicated database. `api-gateway` has zero database/Flyway dependencies.
2. **Migration Naming Convention:**
   - Versioned migrations (immutable once merged to `main`): `V<NNN>__<snake_case_description>.sql` (zero-padded 3 digits, e.g., `V001__identity_core_tables.sql`, `V002__identity_datarights_and_messaging.sql`).
   - Repeatable migrations (only for idempotent reference views/functions if ever needed): `R__<description>.sql`.
   - **Never edit an already-merged `V*` migration file.** Always author a new forward migration.
3. **Hibernate Schema Validation Mandate:**
   - Every service sets `spring.jpa.hibernate.ddl-auto=validate` in `local`, `test`, `staging`, and `prod` (NEVER `update` or `create-drop`). Flyway is the **sole** DDL mechanism; Hibernate strictly verifies JPA mappings match Flyway DDL on startup!

---

## 2. Mapped Future Migration Groups (All 7 Databases · 61 Tables)

| Database (`Service`) | Table Count | Planned Migration Files (`src/main/resources/db/migration/`) | Tables & Special Constraints Provisioned |
|---|---:|---|---|
| **`identity_db`** (`identity-service`) | **9** | `V001__identity_core_tables.sql`<br>`V002__identity_datarights_and_messaging.sql` | `users` (partial unique `LOWER(email)`), `user_profiles` (`INR` default), `auth_identities`, `refresh_sessions`, `verification_tokens`, `data_rights_requests`, `data_rights_service_tasks`, `outbox_events`, `processed_events` |
| **`consent_audit_db`** (`consent-service`) | **8** | `V001__consent_and_token_vault.sql`<br>`V002__audit_events_and_messaging.sql`<br>`V003__consent_immutability_grants.sql` | `consent_records` (`CHECK NOT (granted_scopes ? 'insights:write')`), `consent_history`, `external_connections`, `encrypted_token_secrets` (12-byte IV check), `oauth_auth_states` (`PF-04`), `audit_events`, `outbox_events`, `processed_events` + **`REVOKE UPDATE, DELETE` on `audit_events` & `consent_history` from app runtime role** |
| **`expense_db`** (`expense-service`) | **9** | `V001__expense_ledger_and_budgets.sql`<br>`V002__expense_import_pipeline.sql`<br>`V003__expense_messaging_and_seed_categories.sql` | `categories`, `transactions` (5 `DEC-13` types, `NUMERIC(19,4) > 0`, `DATE`, self-FK), `budgets`, `import_batches`, `import_staged_rows`, `import_validation_errors`, `duplicate_match_rules`, `outbox_events`, `processed_events` + system default categories |
| **`analytics_db`** (`analytics-service`) | **8** | `V001__analytics_projections_and_fx.sql`<br>`V002__analytics_calculations_and_messaging.sql` | `fx_rate_snapshots` (`NUMERIC(18,8)`), `dashboard_projections`, `period_financial_summaries`, `net_worth_snapshots`, `net_worth_components` (DB-enforced `BR-15` FX provenance check), `calculation_runs`, `outbox_events`, `processed_events` |
| **`portfolio_db`** (`portfolio-service`) | **9** | `V001__portfolio_connections_and_catalog.sql`<br>`V002__portfolio_snapshots_and_messaging.sql` | `provider_connection_refs` (zero tokens), `provider_capabilities` (`CHECK is_read_only_verified = TRUE`), `instruments`, `asset_classifications`, `portfolio_snapshots`, `holding_snapshots` (`NUMERIC(20,8)`), `market_data_points`, `outbox_events`, `processed_events` |
| **`news_db`** (`news-service`) | **8** | `V001__news_catalog_and_entities.sql`<br>`V002__news_user_tables_and_messaging.sql` | `news_articles` (zero full body, `CHECK is_untrusted_external = TRUE`), `article_entities`, `entity_aliases`, `watchlists`, `article_bookmarks`, `article_relevance_matches` (`CHECK causal_claim = FALSE`), `outbox_events`, `processed_events` |
| **`ai_cfo_db`** (`ai-cfo-service`) | **10** | `V001__ai_conversations_and_tools.sql`<br>`V002__ai_memory_and_preferences.sql`<br>`V003__ai_usage_safety_and_messaging.sql` | `conversations`, `chat_messages`, `ai_tool_executions`, `financial_memories` (`CHECK approval_status <> 'APPROVED' OR approved_by_user_at IS NOT NULL`), `memory_consent_logs`, `ai_user_preferences` (`PF-03`), `model_usage_records`, `ai_safety_audits`, `outbox_events`, `processed_events` |

---

## 3. Local Provisioning, Roles & Dual-Role Immutability Pattern

1. **Local Docker Bootstrap (`infra/docker/postgres/init/01-init-databases-and-roles.sql`):**
   - Creates 7 separate databases (`identity_db`, `consent_audit_db`, `expense_db`, `analytics_db`, `portfolio_db`, `news_db`, `ai_cfo_db`).
   - Creates **7 separate least-privilege runtime roles** (`identity_app`, `consent_app`, `expense_app`, `analytics_app`, `portfolio_app`, `news_app`, `ai_cfo_app`) plus dedicated migration owner roles (`*_migrator`) where needed (especially `consent_migrator` vs `consent_app` so `consent_app` CANNOT `UPDATE` or `DELETE` rows in `audit_events` or `consent_history`!).
   - Each role has `REVOKE ALL ON DATABASE ... FROM PUBLIC` and `CONNECT` granted strictly to its own database — making cross-service JDBC queries fail at the PostgreSQL authentication layer even in local dev!

---

## 4. Expand-Contract Evolution, Forward-Fix & Seed Data Policy

1. **Zero-Downtime Expand-Contract Migrations (ECS Rolling Deploys):**
   - Never drop/rename a column or tighten a `NOT NULL` constraint in the same release as application code removal.
   - **Expand** (Release N): Add nullable column / new constraint / backfill; code reads both & writes new.
   - **Contract** (Release N+1): Drop deprecated column after old ECS tasks drain.
2. **Forward-Fix Over Destructive Rollback:**
   - Flyway `undo` migrations are NOT used in production financial databases (dropping tables/columns risks irreversible financial data loss). Every production schema regression is resolved via a tested forward-fix migration (`V<N+1>`), backed by pre-migration RDS snapshots (`A-NFR-12`, `OQ-05`).
3. **Seed Data Rules:**
   - Allowed in Flyway (`V*` idempotent `INSERT ... ON CONFLICT DO NOTHING`): system default expense/income categories (`EXP-03`, pending `OQ-27` income list), platform default `duplicate_match_rules` (`OQ-31`), and core canonical India/US `entity_aliases` (`OQ-11`).
   - **Strictly forbidden in Flyway:** synthetic demo users, test transactions, fake holdings, or hardcoded credentials (dev fixtures live strictly in optional local seed scripts / test fixtures).

---

## 5. Testcontainers & Schema Validation Gate

- Every service's CI suite spins up **Testcontainers `2.0.5` PostgreSQL `16-alpine`** via `@ServiceConnection`, runs all Flyway `V*` migrations from an empty DB, executes Hibernate `ddl-auto=validate`, and tests every DB-level `CHECK` / `UNIQUE` / `FK` / role-immutability constraint directly against PostgreSQL (e.g., verifying `insights:write` insert fails, `causal_claim = true` fails, unapproved memory without `approved_by_user_at` fails, cross-currency `net_worth_components` without `fx_rate_snapshot_id` fails).
