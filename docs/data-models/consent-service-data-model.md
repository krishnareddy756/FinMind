# FinMind — Consent, Token Vault and Audit Data Model (`consent_audit_db`)

| Field | Value |
|---|---|
| Owning Service | `consent-service` |
| Database Name | `consent_audit_db` (PostgreSQL, exclusive ownership — `DEC-05`) |
| Redis Usage | **No** — Consent checks, OAuth token encryption/revocation, and audit persistence require strong PostgreSQL ACID consistency without cache-staleness exposure (`ADR-005`, `ADR-008`). |
| BRD Requirements | `IAM-07`, `PORT-01`, `PORT-08`, `MCP-02`, `MCP-03`, `MCP-07`, `BR-01`, `BR-03`, `A-SEC-09`, `A-SEC-10`, `A-SEC-13`–`16`, `A-MCS-01`, `A-MCS-02`, `A-MCS-07`, `AC-02`, `AC-07`, `AC-15`, `AC-18` |
| Linked ADRs & OQs | `ADR-002`, `ADR-008`, `ADR-011` · `OQ-06`, `OQ-21`, `OQ-22`, `OQ-38`, `OQ-54` |

---

## 1. Domain Model (DDD)

### Aggregates, Roots, Entities & Value Objects
1. **`ConsentGovernance` Aggregate (Root: `consent_records`):**
   - **Entities:** `consent_records` (active/current state per `(user_id, provider_code, purpose)`), `consent_history` (**strictly immutable append-only** ledger of every grant, scope update, expiry, or revocation).
   - **Value Objects:** `ProviderCode` (`INDMONEY_MCP`, future gated providers), `ConsentPurpose` (`PORTFOLIO_READ_ONLY`, future `TRANSACTION_AGGREGATION`), `GrantedScopes` (validated array — **strictly prohibits `insights:write` or any write/trade scope** per `BR-02`, `MCP-03`, Spike 2).
   - **Invariants:**
     - Every external connection requires an `ACTIVE` `consent_records` row (`BR-03`).
     - Revocation transitions `consent_records.status = 'REVOKED'`, appends an immutable `consent_history` entry, marks `external_connections.status = 'REVOKED'`, and physically deletes `encrypted_token_secrets` **in the same local ACID transaction**, plus enqueues `consent.revoked.v1` in `outbox_events` (`AC-07`).
2. **`ExternalConnectionVault` Aggregate (Root: `external_connections`):**
   - **Entities:** `external_connections` (lifecycle & connection state), `encrypted_token_secrets` (1:0..1 KMS envelope-encrypted OAuth access/refresh ciphertext & encrypted DEK).
   - **Invariants:**
     - **Zero plaintext tokens** ever stored (`A-SEC-09`, `AC-15`).
     - `encrypted_token_secrets` may exist ONLY while `external_connections.status IN ('CONNECTED', 'REFRESH_REQUIRED')` and linked `consent_records.status = 'ACTIVE'`.
     - Per-user token isolation (`A-MCS-01`): every lookup enforces `(user_id, provider_code)`.
3. **`ImmutableAuditLog` (Append-Only Entity: `audit_events`):**
   - Stores redacted security, consent, transaction-mutation, MCP-invocation, and data-rights audit events ingested asynchronously from all 7 services via RabbitMQ (`A-MCS-07`).
   - **Invariant:** Strictly append-only (`REVOKE UPDATE, DELETE` at PostgreSQL DB-role level); payloads are scrubbed of tokens, passwords, and sensitive financial values before insert (`A-SEC-10`, `AC-15`).

4. **`OAuthAuthState` (Ephemeral PKCE Entity: `oauth_auth_states` — Reconciled `PF-04` / `DMD-016`):**
   - Stores short-lived (~10 min TTL), single-use OAuth 2.1 PKCE `state_hash` (SHA-256) and KMS envelope-encrypted `code_verifier` bound strictly to `(user_id, consent_record_id, provider_code)` between `/connections/{provider}/initiate` and `/callback` (`PORT-01`, `MCP-02`). Keeps `consent-service` 100% Redis-free (`ADR-005`) while eliminating plaintext verifier storage.

---

```mermaid
erDiagram
    consent_records ||--o{ consent_history : "records immutable trail"
    consent_records ||--o| external_connections : "authorizes"
    external_connections ||--o| encrypted_token_secrets : "protects via KMS"

    consent_records ||--o{ oauth_auth_states : "binds ephemeral PKCE"

    consent_records {
        uuid id PK
        uuid user_id
        varchar provider_code
        varchar purpose
        varchar consent_version
        jsonb granted_scopes
        varchar status
        timestamptz granted_at
        timestamptz expires_at
        timestamptz revoked_at
        bigint version
        timestamptz created_at
        timestamptz updated_at
    }

    consent_history {
        uuid id PK
        uuid consent_record_id FK
        uuid user_id
        varchar event_action
        varchar consent_version
        jsonb scopes_snapshot
        varchar actor_type
        uuid correlation_id
        timestamptz created_at
    }

    external_connections {
        uuid id PK
        uuid user_id
        uuid consent_record_id FK
        varchar provider_code
        varchar provider_account_ref
        varchar status
        varchar last_error_code
        timestamptz connected_at
        timestamptz last_token_refresh_at
        timestamptz disconnected_at
        bigint version
        timestamptz created_at
        timestamptz updated_at
    }

    encrypted_token_secrets {
        uuid connection_id PK,FK
        uuid user_id
        varchar kms_key_id
        bytea encrypted_dek
        bytea access_token_ciphertext
        bytea access_token_iv
        bytea refresh_token_ciphertext
        bytea refresh_token_iv
        timestamptz access_token_expires_at
        timestamptz refresh_token_expires_at
        integer rotation_count
        timestamptz last_rotated_at
        timestamptz created_at
        timestamptz updated_at
    }

    audit_events {
        uuid id PK
        uuid user_id
        varchar actor_type
        varchar source_service
        varchar action
        varchar resource_type
        varchar resource_id
        varchar outcome
        uuid correlation_id
        jsonb redacted_metadata
        timestamptz occurred_at
        timestamptz created_at
    }

    oauth_auth_states {
        char_64 state_hash PK
        uuid user_id
        uuid consent_record_id FK
        varchar provider_code
        varchar kms_key_id
        bytea encrypted_dek
        bytea encrypted_code_verifier
        bytea code_verifier_iv
        varchar return_path
        timestamptz expires_at
        timestamptz consumed_at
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

## 3. Table-by-Table Data Dictionary (`consent_audit_db`)

### 3.1 `consent_records`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | Referenced opaquely by `portfolio_db.provider_connection_refs`. |
| `user_id` | `UUID` | `NOT NULL` | Opaque ref to `identity_db.users(id)` (NO cross-DB FK — `DEC-05`). |
| `provider_code` | `VARCHAR(48)` | `NOT NULL`, `CHECK (provider_code IN ('INDMONEY_MCP'))` *(extensible via migration)* | `DEC-14` gated. |
| `purpose` | `VARCHAR(64)` | `NOT NULL`, `CHECK (purpose IN ('PORTFOLIO_READ_ONLY'))` | Purpose-specific consent (`BR-03`, `IAM-07`). |
| `consent_version` | `VARCHAR(32)` | `NOT NULL` | Consent disclosure text version (`A-SEC-14`). |
| `granted_scopes` | `JSONB` | `NOT NULL`, `CHECK (NOT (granted_scopes ? 'insights:write'))` | Enforces read-only scopes (`portfolio:read`, `market:read`) at DB constraint level (`BR-02`, `MCP-03`, Spike 2!). |
| `status` | `VARCHAR(24)` | `NOT NULL`, `CHECK (status IN ('ACTIVE','EXPIRED','REVOKED'))` | — |
| `granted_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `expires_at` | `TIMESTAMPTZ` | `NULL` | Provider consent expiry if bounded. |
| `revoked_at` | `TIMESTAMPTZ` | `NULL` | UTC revocation time (`AC-07`). |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| **Unique constraint** | `uq_consent_active_user_provider` | Partial unique `(user_id, provider_code, purpose) WHERE status = 'ACTIVE'` | At most one active consent per user/provider/purpose. |

### 3.2 `consent_history` *(Strictly Append-Only / Immutable)*
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `consent_record_id` | `UUID` | `NOT NULL`, `FK → consent_records(id) ON DELETE RESTRICT` | Immutable compliance trail (`A-SEC-14`). |
| `user_id` | `UUID` | `NOT NULL` | Denormalized for fast user-scoped compliance queries. |
| `event_action` | `VARCHAR(32)` | `NOT NULL`, `CHECK (event_action IN ('GRANTED','SCOPE_RENEWED','EXPIRED','REVOKED_BY_USER','REVOKED_BY_PROVIDER','REVOKED_ACCOUNT_DELETION'))` | — |
| `consent_version` | `VARCHAR(32)` | `NOT NULL` | Disclosure version active at event time. |
| `scopes_snapshot` | `JSONB` | `NOT NULL` | Exact scopes granted/revoked. |
| `actor_type` | `VARCHAR(24)` | `NOT NULL`, `CHECK (actor_type IN ('USER','SYSTEM','PROVIDER'))` | — |
| `correlation_id` | `UUID` | `NOT NULL` | Trace linkage (`A-ERR-11`). |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC (no `updated_at`). |

### 3.3 `external_connections`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | Referenced opaquely by `portfolio_db.provider_connection_refs`. |
| `user_id` | `UUID` | `NOT NULL` | Tenant isolation (`BR-01`). |
| `consent_record_id` | `UUID` | `NOT NULL`, `FK → consent_records(id) ON DELETE RESTRICT` | Guarantees no connection exists without consent (`BR-03`). |
| `provider_code` | `VARCHAR(48)` | `NOT NULL` | Matches `consent_records.provider_code`. |
| `provider_account_ref` | `VARCHAR(128)` | `NULL` | Opaque/hashed provider subject reference (never raw mobile/PAN/MPIN). |
| `status` | `VARCHAR(24)` | `NOT NULL`, `CHECK (status IN ('PENDING_AUTH','CONNECTED','REFRESH_REQUIRED','REVOKED','ERROR'))` | Surfaces `MCP-06` & `A-ERR-05` state. |
| `provider_revoke_status` | `VARCHAR(24)` | `NOT NULL DEFAULT 'NOT_APPLICABLE'`, `CHECK (provider_revoke_status IN ('NOT_APPLICABLE','PENDING','REVOKED','FAILED_RETRYING'))` | Tracks RFC 7009 `/revoke` completion (`MCP-07`). |
| `last_error_code` | `VARCHAR(64)` | `NULL` | Sanitized error code (never raw stack/token). |
| `connected_at` / `last_token_refresh_at` / `disconnected_at` | `TIMESTAMPTZ` | `NULL` | Lifecycle timestamps (UTC). |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| **Unique constraint** | `uq_external_connections_active` | Partial unique `(user_id, provider_code) WHERE status IN ('PENDING_AUTH','CONNECTED','REFRESH_REQUIRED')` | One active connection per user/provider. |

### 3.4 `encrypted_token_secrets` *(KMS Envelope-Encrypted Vault — Hard-Deleted on Revoke)*
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `connection_id` | `UUID` | `PK`, `FK → external_connections(id) ON DELETE CASCADE` | 1:0..1 with active connection. |
| `user_id` | `UUID` | `NOT NULL` | Mandatory secondary ownership check (`BR-01`, `A-MCS-01`). |
| `kms_key_id` | `VARCHAR(256)` | `NOT NULL` | AWS KMS CMK ARN / Key ID (or local dev KMS key alias — `A-SEC-09`). |
| `encrypted_dek` | `BYTEA` | `NOT NULL` | KMS-wrapped AES-256-GCM Data Encryption Key. |
| `access_token_ciphertext` | `BYTEA` | `NOT NULL` | AES-256-GCM encrypted OAuth access token. |
| `access_token_iv` | `BYTEA` | `NOT NULL`, `CHECK (octet_length(access_token_iv) = 12)` | Unique 96-bit GCM nonce. |
| `refresh_token_ciphertext` | `BYTEA` | `NULL` | AES-256-GCM encrypted refresh token (if issued by provider). |
| `refresh_token_iv` | `BYTEA` | `NULL`, `CHECK (refresh_token_iv IS NULL OR octet_length(refresh_token_iv) = 12)` | Unique 96-bit GCM nonce. |
| `access_token_expires_at` / `refresh_token_expires_at` | `TIMESTAMPTZ` | `NULL` | Drives proactive refresh before expiry. |
| `rotation_count` | `INTEGER` | `NOT NULL DEFAULT 0` | Token rotation audit counter (`A-MCS-02`). |
| `last_rotated_at` | `TIMESTAMPTZ` | `NULL` | UTC. |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |

### 3.5 `audit_events` *(Strictly Append-Only / Immutable)*
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | Matches RabbitMQ `eventId` for natural deduplication. |
| `user_id` | `UUID` | `NULL` | Null only for anonymous pre-auth failures (e.g., unknown email login attempt). |
| `actor_type` | `VARCHAR(24)` | `NOT NULL`, `CHECK (actor_type IN ('USER','SYSTEM','EXTERNAL_WEBHOOK'))` | — |
| `source_service` | `VARCHAR(48)` | `NOT NULL` | Producing microservice name. |
| `action` | `VARCHAR(96)` | `NOT NULL` | E.g., `CONSENT_GRANTED`, `TOKEN_BROKER_ISSUED`, `TRANSACTION_DELETED`, `MCP_TOOL_INVOKED`, `ACCOUNT_DELETION_REQUESTED`. |
| `resource_type` | `VARCHAR(64)` | `NOT NULL` | E.g., `EXTERNAL_CONNECTION`, `TRANSACTION`, `CONVERSATION`. |
| `resource_id` | `VARCHAR(128)` | `NULL` | Opaque resource UUID. |
| `outcome` | `VARCHAR(16)` | `NOT NULL`, `CHECK (outcome IN ('SUCCESS','DENIED','FAILURE'))` | `A-MCS-07`. |
| `correlation_id` | `UUID` | `NOT NULL` | End-to-end support debugging (`A-ERR-11`). |
| `redacted_metadata` | `JSONB` | `NOT NULL DEFAULT '{}'::jsonb` | Strictly scrubbed of secrets, tokens, passwords, and raw financial amounts (`A-SEC-10`, `AC-15`). |
| `occurred_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC event origin timestamp. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC ingestion timestamp. |

### 3.6 `oauth_auth_states` *(Ephemeral Single-Use PKCE Store — Reconciled `PF-04` / `DMD-016`)*
- `state_hash CHAR(64) PK` (SHA-256 of opaque `state`), `user_id UUID NOT NULL`, `consent_record_id UUID NOT NULL FK → consent_records(id) ON DELETE CASCADE`, `provider_code VARCHAR(48) NOT NULL`, `kms_key_id VARCHAR(256) NOT NULL`, `encrypted_dek BYTEA NOT NULL`, `encrypted_code_verifier BYTEA NOT NULL` (AES-256-GCM ciphertext), `code_verifier_iv BYTEA NOT NULL CHECK (octet_length(code_verifier_iv) = 12)`, `return_path VARCHAR(128) NULL`, `expires_at TIMESTAMPTZ NOT NULL` (10 min TTL), `consumed_at TIMESTAMPTZ NULL`, `created_at TIMESTAMPTZ NOT NULL`. Pruned hourly once expired/consumed; hard-deleted on `IAM-06`.

- **Messaging tables:** `outbox_events`, `processed_events` (per [data-modeling-standards.md §4](data-modeling-standards.md#4-standard-messaging-reliability-tables-every-stateful-microservice)).

---

## 4. Security, Immutability, Query Patterns, and Performance

- **DB-Level Immutability:** Application DB role for `consent-service` is granted `INSERT, SELECT` ONLY (explicit `REVOKE UPDATE, DELETE`) on `audit_events` and `consent_history`.
- **Consent Revocation Effect:** Single DB transaction updates `consent_records`, inserts `consent_history`, updates `external_connections`, **hard-deletes `encrypted_token_secrets`**, and inserts `consent.revoked.v1` into `outbox_events`.
- **Indexes (Each tied to a query pattern):**
  - `idx_consent_records_user_provider (user_id, provider_code, status)` — Settings > Connections & token-broker active-consent check.
  - `idx_consent_history_user_time (user_id, created_at DESC)` — Consent history display (`OQ-54`) & compliance export (`IAM-06`).
  - `idx_external_connections_user_status (user_id, status)` — Active connection lookup (`PORT-01`, `MCP-06`).
  - `idx_audit_events_user_occurred (user_id, occurred_at DESC, id DESC)` — Keyset-paginated user audit inspection (`OQ-54`).
  - `idx_audit_events_correlation (correlation_id)` — Support/incident correlation lookup (`A-ERR-11`).
- **Partitioning Trigger:** `audit_events` starts unpartitioned; switch to monthly range partitioning on `occurred_at` once volume approaches `50M` rows or retention archival requires fast partition drops (`OQ-22`, `OQ-54`).
