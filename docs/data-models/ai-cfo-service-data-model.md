# FinMind — AI CFO Service Data Model (`ai_cfo_db`)

| Field | Value |
|---|---|
| Owning Service | `ai-cfo-service` *(zero direct database access to any other service — `DEC-05`, `AI-16`)* |
| Database Name | `ai_cfo_db` (PostgreSQL, exclusive ownership — `DEC-05`) |
| Redis Usage | **Yes** — `ai:quota:msg:<user_id>:<yyyy-mm-dd>` & `ai:quota:tok:<user_id>:<yyyy-mm-dd>` (daily per-user AI message/token budgets protecting platform-paid `GEMINI_API_KEY` — `DEC-11`, `R-08`, `OQ-45`) |
| BRD Requirements | `AI-01`–`AI-07`, `AI-10`–`AI-16`, `BR-01`, `BR-02`, `BR-09`–`13`, `A-ORC-05`, `A-MEM-01`–`05`, `A-AIR-01`–`08`, `A-SEC-18`–`25`, `A-OBS-03`, `A-AIQ-01`–`04`, `AC-02`, `AC-08`, `AC-11`–`17`, `PAC-11`–`14`, `PAC-17`, `PAC-18` |
| Linked ADRs & OQs | `ADR-002`, `ADR-005`, `ADR-009`, `ADR-010` · `OQ-13`, `OQ-22`, `OQ-42`, `OQ-43`, `OQ-44`, `OQ-45`, `OQ-46`, `OQ-48` |

---

## 1. Domain Model (DDD)

### Aggregates, Roots, Entities & Value Objects
1. **`Conversation` Aggregate (Root: `conversations` + Children: `chat_messages`, `ai_tool_executions`):**
   - Owns persistent user conversation threads (`AI-07`, `AC-14`) strictly scoped by `user_id` (`BR-01`).
   - `chat_messages` records user turns, grounded assistant replies, clarification requests (`AI-13`), structured source citations (`AC-12`), data-freshness metadata (`A-AIR-02`), partial/failed-source disclosures (`AI-15`, `AC-13`), and optional user feedback (`OQ-48`).
   - `ai_tool_executions` is an **immutable append-only** execution log per assistant turn capturing tool name, target service, latency, status, sanitized input parameters (**zero `userId` parameter — Spike 4**), and **redacted/minimized output summaries** (avoiding copying full raw financial ledgers into long-lived memory per `A-MEM-05` & `I-11`, subject to `OQ-43`).
2. **`FinancialMemory` Aggregate (Root: `financial_memories` + Audit Trail: `memory_consent_logs`):**
   - Stores ONLY stable preferences, user-stated informational goals (`AS-04`), and facts **explicitly approved by the user** (`A-MEM-02`, `PAC-17`).
   - **Hard Approval Invariant:** Only rows with `approval_status = 'APPROVED'` AND `approved_by_user_at IS NOT NULL` AND `deleted_at IS NULL` may ever be injected into a Gemini prompt! Schema supports both `USER_MANUAL` and `AI_PROPOSED_USER_APPROVED` origins so `OQ-42` remains open to Product Owner decision without schema rework.
   - **Live-Over-Memory Invariant (`A-MEM-03`):** Live portfolio, expense, and news tools fetched at query time always supersede stored memory.
   - **User Control & Cascade Deletion (`A-MEM-04`, `AC-14`):** Users can inspect, edit, disable, and delete memory items; deletion logs an immutable `memory_consent_logs` entry and purges derived summaries under `OQ-22`.
3. **`ModelUsageAccounting` (Immutable Entity: `model_usage_records`):**
   - Captures per-call Gemini token consumption (`prompt_tokens`, `completion_tokens`, `total_tokens`), latency, model ID, billing tier (`PAID_TIER` required for prod privacy — `R-16`), and estimated USD cost (`A-OBS-03`, `R-08`, `OQ-45`).
4. **`AiSafetyAudit` (Immutable Entity: `ai_safety_audits`):**
   - Records every prompt-injection guard check, directive buy/sell advice policy block (`BR-13`), secret-pattern block (`AC-15`), tool allowlist denial (`AI-16`), and schema fallback (`A-ERR-10`) for security observability and AI quality evaluation (`A-AIQ-01`–`04`, `OQ-44`).

5. **`AiUserPreferences` (Entity: `ai_user_preferences` — Reconciled `PF-03` / `DMD-015`):**
   - Stores per-user global AI memory opt-in/opt-out (`memory_enabled`) and default conversation history persistence preference (`default_history_enabled`) backing `GET/PATCH /api/v1/ai/memory/settings` (`A-MEM-04`, `AC-14`, `OQ-43`).

### Non-Duplication Rule
- `ai_cfo_db` **never** replicates `transactions` (`expense_db`), `holding_snapshots` (`portfolio_db`), `encrypted_token_secrets` (`consent_audit_db`), or raw `news_articles` (`news_db`). Citations reference only article URL, publisher, headline, and publication timestamp (`AC-12`).

---

## 2. Entity-Relationship Diagram

```mermaid
erDiagram
    conversations ||--o{ chat_messages : "contains"
    chat_messages ||--o{ ai_tool_executions : "invokes tools"
    chat_messages ||--o{ model_usage_records : "accounts tokens"
    chat_messages ||--o{ ai_safety_audits : "records guardrails"
    conversations ||--o{ financial_memories : "optionally proposes"
    financial_memories ||--o{ memory_consent_logs : "audits consent"

    conversations {
        uuid id PK
        uuid user_id
        varchar title
        boolean history_enabled
        boolean is_archived
        timestamptz last_message_at
        bigint version
        timestamptz created_at
        timestamptz updated_at
        timestamptz deleted_at
    }

    chat_messages {
        uuid id PK
        uuid conversation_id FK
        uuid user_id
        varchar role
        text content
        varchar prompt_version
        varchar model_id
        boolean is_partial
        jsonb failed_sources_json
        jsonb citations_json
        jsonb freshness_metadata_json
        jsonb fact_calc_labels_json
        varchar user_feedback
        uuid correlation_id
        timestamptz created_at
        timestamptz deleted_at
    }

    ai_tool_executions {
        uuid id PK
        uuid message_id FK
        uuid conversation_id FK
        uuid user_id
        varchar tool_name
        varchar target_service
        varchar execution_status
        integer latency_ms
        jsonb sanitized_args_json
        jsonb redacted_result_summary
        varchar error_code
        uuid correlation_id
        timestamptz created_at
    }

    financial_memories {
        uuid id PK
        uuid user_id
        varchar memory_category
        varchar memory_key
        varchar memory_value
        varchar source_origin
        uuid source_conversation_id FK
        varchar approval_status
        timestamptz approved_by_user_at
        boolean contains_sensitive_data
        timestamptz retention_expires_at
        bigint version
        timestamptz created_at
        timestamptz updated_at
        timestamptz deleted_at
    }

    memory_consent_logs {
        uuid id PK
        uuid memory_id FK
        uuid user_id
        varchar consent_action
        uuid correlation_id
        timestamptz created_at
    }

    model_usage_records {
        uuid id PK
        uuid user_id
        uuid conversation_id FK
        uuid message_id FK
        varchar provider_code
        varchar model_id
        varchar billing_tier
        integer prompt_tokens
        integer completion_tokens
        integer total_tokens
        integer latency_ms
        numeric estimated_cost_usd
        integer http_status
        uuid correlation_id
        timestamptz created_at
    }

    ai_safety_audits {
        uuid id PK
        uuid user_id
        uuid message_id FK
        varchar check_type
        varchar outcome
        jsonb violation_codes_json
        varchar prompt_version
        varchar model_id
        uuid correlation_id
        timestamptz created_at
    }

    ai_user_preferences {
        uuid user_id PK
        boolean memory_enabled
        boolean default_history_enabled
        bigint version
        timestamptz created_at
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

## 3. Table-by-Table Data Dictionary (`ai_cfo_db`)

### 3.1 `conversations`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `user_id` | `UUID` | `NOT NULL` | Tenant isolation (`BR-01`, `AC-02`, `AC-14`). |
| `title` | `VARCHAR(160)` | `NOT NULL` | User-editable or auto-titled thread name. |
| `history_enabled` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | Supports conversation opt-out if approved (`OQ-43`). |
| `is_archived` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | — |
| `derived_summary` | `TEXT` | `NULL` | Optional rolling summary; MUST be cleared on memory/conversation deletion (`A-MEM-04`). |
| `last_message_at` | `TIMESTAMPTZ` | `NULL` | UTC sort key. |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `deleted_at` | `TIMESTAMPTZ` | `NULL` | Soft delete; physically purged on `IAM-06` deletion (`AC-14`, `OQ-22`). |

### 3.2 `chat_messages`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `conversation_id` | `UUID` | `NOT NULL`, `FK → conversations(id) ON DELETE CASCADE` | — |
| `user_id` | `UUID` | `NOT NULL` | Direct tenant guard (`BR-01`). |
| `role` | `VARCHAR(24)` | `NOT NULL`, `CHECK (IN ('USER','ASSISTANT','CLARIFICATION','SYSTEM_ERROR'))` | Explicitly distinguishes `AI-13` clarification turns. |
| `content` | `TEXT` | `NOT NULL` | Validated message text (never contains `GEMINI_API_KEY` or tokens — `AC-15`). |
| `prompt_version` | `VARCHAR(32)` | `NULL` | Versioned system prompt ref (`A-ORC-05`). |
| `model_id` | `VARCHAR(64)` | `NULL` | Exact Gemini model used (`A-ORC-04`, `OQ-13`). |
| `is_partial` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Discloses partial/degraded answer (`AI-15`, `AC-13`). |
| `failed_sources_json` | `JSONB` | `NOT NULL DEFAULT '[]'::jsonb` | Names failed tools/providers (`AI-15`). |
| `citations_json` | `JSONB` | `NOT NULL DEFAULT '[]'::jsonb` | External news links, publishers, UTC timestamps (`AI-14`, `AC-12`). |
| `freshness_metadata_json` | `JSONB` | `NOT NULL DEFAULT '{}'::jsonb` | Reporting period, currency, valuation/retrieval timestamps (`A-AIR-02`). |
| `fact_calc_labels_json` | `JSONB` | `NOT NULL DEFAULT '[]'::jsonb` | Distinguishes retrieved facts, deterministic calcs & AI interpretation (`BR-10`). |
| `user_feedback` | `VARCHAR(16)` | `NULL`, `CHECK (user_feedback IS NULL OR user_feedback IN ('UP','DOWN'))` | Supports `A-PA-04` if feedback UI approved (`OQ-48`). |
| `correlation_id` | `UUID` | `NOT NULL` | Trace linkage (`A-ERR-11`). |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `deleted_at` | `TIMESTAMPTZ` | `NULL` | Soft delete. |

### 3.3 `ai_tool_executions` *(Immutable Append-Only)*
- `id UUID PK`, `message_id UUID NOT NULL FK → chat_messages(id) ON DELETE CASCADE`, `conversation_id UUID NOT NULL FK → conversations(id) ON DELETE CASCADE`, `user_id UUID NOT NULL`, `tool_name VARCHAR(96) NOT NULL`, `target_service VARCHAR(48) NOT NULL`, `execution_status VARCHAR(32) NOT NULL CHECK (IN ('SUCCESS','TIMEOUT','CIRCUIT_OPEN','DENIED_ALLOWLIST','TURN_CAP_EXCEEDED','ERROR'))`, `latency_ms INT NOT NULL CHECK (latency_ms >= 0)`, `sanitized_args_json JSONB NOT NULL DEFAULT '{}'::jsonb` *(no `userId`, no secrets)*, `redacted_result_summary JSONB NOT NULL DEFAULT '{}'::jsonb` *(minimized reference/summary per `A-MEM-05` & `OQ-43`)*, `error_code VARCHAR(64) NULL`, `correlation_id UUID NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.

### 3.4 `financial_memories` & `memory_consent_logs`
- **`financial_memories`:** `id UUID PK`, `user_id UUID NOT NULL`, `memory_category VARCHAR(32) NOT NULL CHECK (IN ('PREFERENCE','STATED_GOAL','STABLE_FACT','CONTEXT_NOTE'))`, `memory_key VARCHAR(96) NOT NULL`, `memory_value VARCHAR(500) NOT NULL`, `source_origin VARCHAR(32) NOT NULL CHECK (IN ('USER_MANUAL','AI_PROPOSED_USER_APPROVED'))` (`OQ-42`), `source_conversation_id UUID NULL FK → conversations(id) ON DELETE SET NULL`, `approval_status VARCHAR(24) NOT NULL CHECK (IN ('PROPOSED','APPROVED','REJECTED','DISABLED','DELETED'))`, `approved_by_user_at TIMESTAMPTZ NULL`, `CHECK (approval_status <> 'APPROVED' OR approved_by_user_at IS NOT NULL)` *(DB-enforced explicit user approval — `PAC-17`!)*, `contains_sensitive_data BOOLEAN NOT NULL DEFAULT FALSE` (`A-MEM-05`), `retention_expires_at TIMESTAMPTZ NULL` (`OQ-22`), `version BIGINT NOT NULL DEFAULT 0`, `created_at / updated_at TIMESTAMPTZ NOT NULL`, `deleted_at TIMESTAMPTZ NULL`.
- **`memory_consent_logs`:** *(Immutable)* `id UUID PK`, `memory_id UUID NOT NULL FK → financial_memories(id) ON DELETE CASCADE`, `user_id UUID NOT NULL`, `consent_action VARCHAR(32) NOT NULL CHECK (IN ('PROPOSED','APPROVED','EDITED','DISABLED','RE_ENABLED','DELETED','CASCADE_SUMMARY_PURGED'))`, `correlation_id UUID NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.

### 3.5 `model_usage_records` & `ai_safety_audits` *(Immutable Append-Only)*
- **`model_usage_records`:** `id UUID PK`, `user_id UUID NOT NULL`, `conversation_id UUID NULL FK → conversations(id) ON DELETE SET NULL`, `message_id UUID NULL FK → chat_messages(id) ON DELETE SET NULL`, `provider_code VARCHAR(32) NOT NULL DEFAULT 'GOOGLE_GEMINI'`, `model_id VARCHAR(64) NOT NULL`, `billing_tier VARCHAR(24) NOT NULL CHECK (IN ('PAID_TIER','DEV_SYNTHETIC'))`, `prompt_tokens INT NOT NULL CHECK (prompt_tokens >= 0)`, `completion_tokens INT NOT NULL CHECK (completion_tokens >= 0)`, `total_tokens INT NOT NULL CHECK (total_tokens >= 0)`, `latency_ms INT NOT NULL CHECK (latency_ms >= 0)`, `estimated_cost_usd NUMERIC(12,6) NULL`, `http_status INT NOT NULL`, `correlation_id UUID NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.
- **`ai_safety_audits`:** `id UUID PK`, `user_id UUID NOT NULL`, `message_id UUID NULL FK → chat_messages(id) ON DELETE SET NULL`, `check_type VARCHAR(40) NOT NULL CHECK (IN ('PROMPT_INJECTION_GUARD','OUTPUT_ADVICE_POLICY','SECRET_LEAK_GUARD','TOOL_ALLOWLIST_GUARD','SCHEMA_VALIDATION'))`, `outcome VARCHAR(24) NOT NULL CHECK (IN ('PASSED','BLOCKED_FALLBACK','FLAGGED'))`, `violation_codes_json JSONB NOT NULL DEFAULT '[]'::jsonb`, `prompt_version VARCHAR(32) NULL`, `model_id VARCHAR(64) NULL`, `correlation_id UUID NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.
- **`ai_user_preferences` *(Reconciled `PF-03` / `DMD-015` — Proposed for PO confirmation alongside `OQ-43`)*:** `user_id UUID PK`, `memory_enabled BOOLEAN NOT NULL DEFAULT TRUE`, `default_history_enabled BOOLEAN NOT NULL DEFAULT TRUE`, `version BIGINT NOT NULL DEFAULT 0`, `created_at / updated_at TIMESTAMPTZ NOT NULL`. Backing `GET/PATCH /api/v1/ai/memory/settings` (`A-MEM-04`, `AC-14`).
- **Messaging tables:** `outbox_events`, `processed_events`.

---

## 4. Query Patterns, Indexing, Performance, and Unresolved Decisions

| Index | Columns | Documented Query Pattern Served |
|---|---|---|
| `idx_conv_user_last_msg` | `(user_id, last_message_at DESC, id DESC) WHERE deleted_at IS NULL` | Conversation sidebar list (`AI-07`, `AC-14`). |
| `idx_chat_msg_conv_created` | `(conversation_id, created_at ASC, id ASC) WHERE deleted_at IS NULL` | Chronological chat transcript & context window loading (`AI-07`). |
| `idx_tool_exec_msg` | `(message_id, created_at ASC)` | Tool audit inspection per assistant answer (`A-AIQ-02`). |
| `idx_fin_mem_user_approved` | `(user_id, memory_category) WHERE approval_status = 'APPROVED' AND deleted_at IS NULL` | Fast prompt-assembly load of active approved memories (`A-MEM-02`). |
| `idx_model_usage_user_created` | `(user_id, created_at DESC)` | Cost monitoring & per-user quota reconciliation (`A-OBS-03`, `OQ-45`). |
| `idx_safety_audits_outcome_time` | `(outcome, created_at DESC)` | Security & AI quality evaluation sampling (`A-AIQ-04`, `OQ-44`). |

- **Partitioning Trigger:** Unpartitioned in MVP; add monthly range partitioning on `chat_messages.created_at`, `ai_tool_executions.created_at`, and `model_usage_records.created_at` once table sizes exceed `50M` rows.
- **Account Deletion (`IAM-06`, `AC-14`):** Hard-deletes `conversations`, `chat_messages`, `ai_tool_executions`, `financial_memories`, `memory_consent_logs`, and `ai_user_preferences` for `user_id`; anonymizes `user_id` on `model_usage_records` / `ai_safety_audits` if aggregate billing/security retention is required (`OQ-21`, `OQ-22`).
- **Unresolved Decisions:** `OQ-13` (exact Gemini model), `OQ-22` (chat/memory retention), `OQ-42` (memory approval UX), `OQ-43` (conversation opt-out & tool-output retention), `OQ-44` (AI quality exit thresholds), `OQ-45` (per-user limits & cost budget), `OQ-46` (legal advice boundary), `OQ-48` (streaming & feedback UI).
