# FinMind — Cross-Service Data Ownership and Boundaries

| Field | Value |
|---|---|
| SDD Phase | Phase 2 — Database Architecture & Data Model Specifications |
| Status | **Proposed — Pending Product-Owner & Engineering Review** |
| Date | 10 December 2026 |
| Governing Decisions | [DEC-01](../decisions/decision-register.md#dec-01), [DEC-05](../decisions/decision-register.md#dec-05), [ADR-002](../architecture/architecture-decisions.md#adr-002), [ADR-005](../architecture/architecture-decisions.md#adr-005) |

---

## 1. Consolidated Cross-Service Domain Ownership Diagram

```mermaid
flowchart TB
    subgraph ID["identity_db (identity-service)"]
        T_U["users & user_profiles<br/>(Authoritative user_id + INR pref)"]
        T_AUTH["auth_identities · refresh_sessions<br/>verification_tokens"]
        T_DR["data_rights_requests<br/>& service_tasks (IAM-06)"]
    end

    subgraph CON["consent_audit_db (consent-service)"]
        T_CR["consent_records & consent_history"]
        T_EC["external_connections · oauth_auth_states<br/>& encrypted_token_secrets (KMS)"]
        T_AUD["audit_events (Append-Only)"]
    end

    subgraph EXP["expense_db (expense-service)"]
        T_TX["transactions (5 DEC-13 types)<br/>categories · budgets"]
        T_IMP["import_batches · staged_rows<br/>validation_errors · dedup_rules"]
    end

    subgraph ANA["analytics_db (analytics-service)"]
        T_DASH["dashboard_projections<br/>period_financial_summaries"]
        T_NW["net_worth_snapshots<br/>& components (PARTIAL)"]
        T_FX["fx_rate_snapshots<br/>calculation_runs"]
    end

    subgraph PORT["portfolio_db (portfolio-service)"]
        T_PCR["provider_connection_refs<br/>(Opaque Ref Only · NO Tokens)"]
        T_SNAP["portfolio_snapshots & holding_snapshots<br/>instruments · classifications · market_data"]
    end

    subgraph NEWS["news_db (news-service)"]
        T_ART["news_articles & article_entities<br/>entity_aliases (Metadata Only)"]
        T_WL["watchlists · article_bookmarks<br/>article_relevance_matches (Non-Causal)"]
    end

    subgraph AI["ai_cfo_db (ai-cfo-service)"]
        T_CONV["conversations · chat_messages<br/>ai_tool_executions (Redacted)"]
        T_MEM["financial_memories (User-Approved)<br/>memory_consent_logs · ai_user_preferences"]
        T_OPS["model_usage_records · ai_safety_audits"]
    end

    T_U -. "Opaque user_id UUID<br/>(JWT sub · ZERO Cross-DB FKs)" .-> CON & EXP & ANA & PORT & NEWS & AI
    T_EC -. "Opaque connection_id & consent_id<br/>+ AMQP consent.revoked.v1" .-> T_PCR
    T_TX -. "REST summary + AMQP<br/>expense.transactions.changed.v1" .-> T_DASH
    T_SNAP -. "REST summary + AMQP<br/>portfolio.snapshot.updated.v1" .-> T_NW
    T_SNAP -. "REST read-only symbols<br/>(Optional · Never balances)" .-> T_WL
    T_TX & T_DASH & T_SNAP & T_ART -. "REST read-only AI tools<br/>(Live context · Never copied to memory)" .-> T_CONV
    ID & EXP & ANA & PORT & NEWS & AI -. "AMQP audit.event.v1<br/>(Redacted)" .-> T_AUD
    T_DR -. "AMQP IAM-06 deletion/export<br/>saga fan-out" .-> CON & EXP & ANA & PORT & NEWS & AI
```

**Hard Boundary Rule:** Dotted arrows represent **opaque UUID references, synchronous REST reads, or asynchronous RabbitMQ events** — **ZERO SQL foreign keys and ZERO cross-database queries exist anywhere in FinMind.**

---

## 2. Cross-Service Data Relationship Matrix

| Data Concept | Authoritative Owner (DB) | Consuming Service(s) | Storage Form in Consumer | Consistency Expectation | Refresh / Invalidation Mechanism | Forbidden Duplication |
|---|---|---|---|---|---|---|
| **User Identity (`user_id`)** | `identity-service` (`identity_db.users`) | All 6 other stateful services | **Opaque `UUID` Reference** (`user_id` column) validated from JWT `sub` | Strong (immutable UUID; active status enforced via JWT/Redis revocation) | JWT issuance; `identity.user.deletion-requested.v1` cleans up on deletion | Never duplicate passwords, OAuth subjects, or refresh tokens outside `identity_db`. |
| **User Profile Preferences** (`currency`, `time_zone`, `locale`) | `identity-service` (`identity_db.user_profiles`) | `analytics-service`, `ai-cfo-service` | **Not persisted** (read via REST `/internal/v1/users/me/preferences` with short request/TTL cache) | Eventual (seconds on profile edit) | On-demand REST fetch | Never copy full `user_profiles` into downstream DBs. |
| **Provider Consent & OAuth Tokens** | `consent-service` (`consent_audit_db`) | `portfolio-service` | **Reference Only** (`provider_connection_refs`: opaque `external_connection_id`, `consent_record_id`, connection status) | Strong for revocation (`consent-service` checks DB before issuing token); eventual (seconds) for status ref | `consent.granted.v1` / `consent.revoked.v1` + on-demand token broker REST | **NEVER** store access tokens, refresh tokens, or KMS DEKs in `portfolio_db` or Redis. |
| **Expense Ledger & Budgets** | `expense-service` (`expense_db`) | `analytics-service`, `ai-cfo-service` | `analytics-service`: **Aggregated Projection** (`period_financial_summaries`, `dashboard_projections`). `ai-cfo-service`: **Ephemeral Live Tool Result** (redacted ref in `ai_tool_executions`) | Eventual (seconds) for `analytics_db` projections; strong when fetched live over REST | `expense.transactions.changed.v1` invalidates Redis & refreshes `analytics_db`; REST fallback on miss | Never copy raw `transactions` rows into `analytics_db` or `ai_cfo_db.financial_memories`. |
| **Portfolio Holdings & Valuations** | `portfolio-service` (`portfolio_db`) | `analytics-service`, `news-service`, `ai-cfo-service` | `analytics-service`: **Component Projection** (`net_worth_components`). `news-service`: **Matched Ticker Symbol Ref Only** (`article_relevance_matches`). `ai-cfo-service`: **Ephemeral Live Tool Result** | Eventual (governed by provider sync cadence `OQ-35` & stale threshold) | `portfolio.snapshot.updated.v1` & `consent.revoked.v1` → `analytics-service`; on-demand REST symbols → `news-service` | Never copy holding quantities, valuations, or P&L into `news_db` or long-lived `ai_cfo_db.financial_memories` (`A-MEM-03`, `A-MEM-05`). |
| **Attributed Financial News** | `news-service` (`news_db`) | `ai-cfo-service` | **Citation Metadata Only** inside `chat_messages.citations_json` (headline, publisher, UTC `publishedAt`, `sourceUrl`) | Eventual (provider ingestion cadence) | On-demand REST news tool | Never store full copyrighted article bodies anywhere (`A-NMC-02`). |
| **Compliance Audit Trail** | `consent-service` (`consent_audit_db.audit_events`) | All 7 services (producers only) | **Outbox-to-Broker Emission Only** (`outbox_events` pruned after publish) | Durable eventual (RabbitMQ + transactional outbox) | `audit.event.v1` | Never persist passwords, JWTs, OAuth tokens, API keys, or raw financial dumps in `audit_events` (`A-SEC-10`). |
| **Deterministic Calculations** | `analytics-service` (`analytics_db.calculation_runs`) & `expense-service` | `ai-cfo-service` | **Narrated Values + Provenance Refs** (`chat_messages.fact_calc_labels_json`) | Strong per invocation | Synchronous REST tool call | Never recompute figures inside LLM prompts (`BR-09`). |

---

## 3. Sensitive Data Non-Duplication Policy (`A-SEC-08`–`10`, `A-MEM-05`)

| Sensitive Asset | Sole Permitted Storage Location | Strictly Prohibited Locations |
|---|---|---|
| User Password Hashes | `identity_db.auth_identities.password_hash` | Logs, RabbitMQ, Redis, any other DB |
| External Provider OAuth Tokens | `consent_audit_db.encrypted_token_secrets` (KMS envelope-encrypted) | `portfolio_db`, `ai_cfo_db`, Redis, RabbitMQ, logs, browser |
| `GEMINI_API_KEY` | AWS Secrets Manager / `.env.local` → `ai-cfo-service` memory only | Any PostgreSQL DB, Redis, Git, browser bundle, logs (`AC-15`) |
| Full Copyrighted News Text | **Nowhere** (`A-NMC-02` — metadata + permitted short snippets only) | `news_db`, `ai_cfo_db` |
| Raw Bank / Broker Payloads | Not persisted beyond normalized canonical entities (unless retention policy `OQ-22` explicitly specifies encrypted ephemeral staging) | `ai_cfo_db`, `audit_events`, general analytics platforms (`A-PA-06`) |

---

## 4. `IAM-06` Account Deletion and Data Export Impact Map Across All 7 Databases

When a user submits an account deletion or data export request in `identity-service`, `identity.user.deletion-requested.v1` / `identity.user.export-requested.v1` fans out via RabbitMQ to all 6 downstream services:

| Service (DB) | On Account Export (`IAM-06`, `OQ-20`) | On Account Deletion (`IAM-06`, `OQ-21`, `OQ-22`) | On Provider Disconnect (`consent.revoked.v1`, `OQ-38`) |
|---|---|---|---|
| `identity-service` (`identity_db` + Redis) | Exports `users`, `user_profiles`, `auth_identities` (excluding `password_hash`), active session metadata | Revokes all `refresh_sessions` + Redis `jti` immediately; marks `DELETION_PENDING` → hard-purges after `OQ-21` grace window | No change to FinMind login |
| `consent-service` (`consent_audit_db`) | Exports `consent_records`, `consent_history`, `external_connections` (excluding `encrypted_token_secrets` & `oauth_auth_states`), user-visible `audit_events` (`OQ-54`) | Invokes provider `/revoke`; **hard-deletes `encrypted_token_secrets` & `oauth_auth_states` immediately**; appends revocation in `consent_history`; retains/pseudonymizes statutory `audit_events` & `consent_history` per `OQ-21`/`OQ-22` | Marks consent/connection `REVOKED`; **hard-deletes `encrypted_token_secrets`**; publishes `consent.revoked.v1` |
| `expense-service` (`expense_db`) | Exports `transactions`, custom `categories`, `budgets`, `import_batches` summary (overlaps `EXP-12` — `I-12`) | Hard-deletes all user rows in `transactions`, custom `categories`, `budgets`, `import_batches`, `import_staged_rows`, `import_validation_errors`, `duplicate_match_rules` | **Unaffected (`BR-16`)** |
| `analytics-service` (`analytics_db` + Redis) | Exports `period_financial_summaries`, `net_worth_snapshots` & components | Hard-deletes all user rows & flushes Redis `ana:dash:<user_id>:*` | Invalidates Redis `ana:dash:<user_id>:*` & removes portfolio `net_worth_components` per `OQ-38` |
| `portfolio-service` (`portfolio_db` + Redis) | Exports `portfolio_snapshots`, `holding_snapshots` (metadata & canonical holdings) | Hard-deletes user `provider_connection_refs`, `portfolio_snapshots`, `holding_snapshots`, and Redis `port:stale:<user_id>:*` | Sets `connection_status = 'REVOKED'`, halts syncs (`AC-07`), flushes Redis stale cache, executes `OQ-38` snapshot cleanup |
| `news-service` (`news_db`) | Exports `watchlists`, `article_bookmarks` | Hard-deletes user `watchlists`, `article_bookmarks`, `article_relevance_matches` (shared `news_articles` untouched) | Clears `HOLDING_REF` entries in `article_relevance_matches` (keeps `WATCHLIST` matches) |
| `ai-cfo-service` (`ai_cfo_db` + Redis) | Exports `conversations`, `chat_messages`, `financial_memories`, `memory_consent_logs`, `ai_user_preferences` | Hard-deletes `conversations` (incl. `derived_summary`), `chat_messages`, `ai_tool_executions`, `financial_memories`, `memory_consent_logs`, `ai_user_preferences`, Redis `ai:quota:*:<user_id>:*`; anonymizes `user_id` on billing/safety logs if required (`OQ-22`) | No deletion of user chats; future AI turns receive `UNAVAILABLE` from `portfolio-service` |
