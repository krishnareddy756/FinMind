# FinMind — Identity Service Data Model (`identity_db`)

| Field | Value |
|---|---|
| Owning Service | `identity-service` |
| Database Name | `identity_db` (PostgreSQL, exclusive ownership — `DEC-05`) |
| Redis Usage | **Yes** — `id:rev:<jti>` (revoked access-token denylist with remaining-TTL), `id:bf:<email_hash>` (brute-force login attempt counter `A-SEC-05`), `id:vfy:<user_id>` (resend cooldown) |
| BRD Requirements | `IAM-01`–`IAM-06`, `BR-01`, `BR-14`, `A-SEC-01`–`05`, `A-SEC-17`, `AC-01`, `AC-02`, `PAC-01`–`PAC-04` |
| Linked ADRs & OQs | `ADR-002`, `ADR-007` · `OQ-03`, `OQ-15`, `OQ-17`, `OQ-18`, `OQ-19`, `OQ-20`, `OQ-21`, `OQ-23`, `OQ-47` |

---

## 1. Domain Model (DDD)

### Aggregates, Roots, Entities & Value Objects
1. **`UserAccount` Aggregate (Root: `users`):**
   - **Entities:** `users` (root), `user_profiles` (1:1 lifecycle created atomically at sign-up — `ADR-002`), `auth_identities` (local email/password credential and/or linked Google OIDC identity), `verification_tokens` (single-use email verification & password-recovery tokens).
   - **Value Objects:** `EmailAddress` (normalized lowercase), `PasswordHash` (Argon2id/BCrypt, never plaintext), `LocalePreference` (`locale`, `time_zone`, `preferred_currency` defaulting to `INR`), `AccountStatus` (`PENDING_VERIFICATION`, `ACTIVE`, `LOCKED`, `DELETION_PENDING`, `DELETED`).
   - **Invariants:**
     - Email is unique across non-deleted accounts (case-insensitive normalized).
     - `user_profiles` always exists 1:1 with `users`; `preferred_currency` defaults to `'INR'` (`DEC-12`) and remains editable (`IAM-04`).
     - Google OIDC identity may link to an existing email/password user **only after verified email ownership** (`IAM-02`, `OQ-18`).
     - External provider connections (`consent-service`) require `email_verified = TRUE` (`IAM-01`, `OQ-19`).
     - `verification_tokens` are single-use (`consumed_at`), time-limited (`expires_at`), and stored strictly as cryptographic hashes (`token_hash`).
2. **`RefreshSession` Aggregate (Root: `refresh_sessions`):**
   - Tracks active refresh-token families per device/browser (`IAM-03`), supporting rotation, reuse detection (`revoked_reason = 'TOKEN_REUSE_DETECTED'`), and "sign out other sessions" (`PAC-01`).
3. **`DataRightsOrchestration` Aggregate (Root: `data_rights_requests`):**
   - **Entities:** `data_rights_requests` (root) + `data_rights_service_tasks` (per-microservice export/deletion completion tracker across the 6 downstream services for `IAM-06`).
   - **Invariant:** A deletion request transitions `users.account_status` to `DELETION_PENDING` and revokes all active `refresh_sessions` atomically before emitting `identity.user.deletion-requested.v1`.

### Mutability, Audit & Non-Duplication
- **Immutable:** `verification_tokens` (except setting `consumed_at`), completed `data_rights_requests`.
- **Mutable:** `users` (status/email verification), `user_profiles`, `auth_identities` (password hash update), `refresh_sessions` (rotation/revocation).
- **Audit:** Emits redacted `audit.event.v1` on registration, login success/failure, OAuth link, password reset, session revocation, profile change, and export/deletion request (never emitting password hashes or raw tokens).
- **Never Duplicated Here:** External provider OAuth tokens (`consent-service`), financial transactions (`expense-service`), holdings (`portfolio-service`), or AI conversations (`ai-cfo-service`).

---

## 2. Entity-Relationship Diagram

```mermaid
erDiagram
    users ||--|| user_profiles : "owns 1:1"
    users ||--o{ auth_identities : "authenticates via"
    users ||--o{ refresh_sessions : "maintains"
    users ||--o{ verification_tokens : "issues"
    users ||--o{ data_rights_requests : "initiates"
    data_rights_requests ||--o{ data_rights_service_tasks : "tracks per service"

    users {
        uuid id PK
        varchar email UK
        boolean email_verified
        varchar account_status
        varchar tos_version
        timestamptz tos_accepted_at
        bigint version
        timestamptz created_at
        timestamptz updated_at
        timestamptz deleted_at
    }

    user_profiles {
        uuid user_id PK,FK
        varchar display_name
        varchar locale
        varchar time_zone
        char_3 preferred_currency
        bigint version
        timestamptz created_at
        timestamptz updated_at
    }

    auth_identities {
        uuid id PK
        uuid user_id FK
        varchar provider
        varchar provider_subject
        varchar password_hash
        boolean verified_ownership
        timestamptz last_login_at
        timestamptz created_at
        timestamptz updated_at
    }

    refresh_sessions {
        uuid id PK
        uuid user_id FK
        uuid token_family_id
        varchar token_hash UK
        varchar user_agent_summary
        varchar ip_prefix
        timestamptz expires_at
        timestamptz revoked_at
        varchar revoked_reason
        timestamptz created_at
    }

    verification_tokens {
        uuid id PK
        uuid user_id FK
        varchar token_type
        varchar token_hash UK
        timestamptz expires_at
        timestamptz consumed_at
        timestamptz created_at
    }

    data_rights_requests {
        uuid id PK
        uuid user_id FK
        varchar request_type
        varchar status
        uuid idempotency_key UK
        varchar export_artifact_ref
        timestamptz expires_at
        bigint version
        timestamptz requested_at
        timestamptz completed_at
    }

    data_rights_service_tasks {
        uuid id PK
        uuid request_id FK
        varchar target_service
        varchar status
        varchar artifact_ref
        varchar error_code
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

## 3. Table-by-Table Data Dictionary (`identity_db`)

### 3.1 `users`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` (`pk_users`) | Canonical platform `userId` (`JWT sub`). |
| `email` | `VARCHAR(320)` | `NOT NULL`, `UNIQUE` (`uq_users_email` on `LOWER(email)` where `deleted_at IS NULL`) | Normalized lowercase (`IAM-01`). |
| `email_verified` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Must be `TRUE` before enabling sensitive integrations (`IAM-01`, `OQ-19`). |
| `account_status` | `VARCHAR(32)` | `NOT NULL`, `CHECK (account_status IN ('PENDING_VERIFICATION','ACTIVE','LOCKED','DELETION_PENDING','DELETED'))` | Lifecycle gate. |
| `failed_login_attempts` | `INTEGER` | `NOT NULL DEFAULT 0`, `CHECK (failed_login_attempts >= 0)` | Brute-force lockout tracking (`OQ-17`, `A-SEC-05`). |
| `locked_until` | `TIMESTAMPTZ` | `NULL` | Temporary lockout window. |
| `tos_version` | `VARCHAR(32)` | `NULL` | Platform Terms/Privacy version accepted (`OQ-23`). |
| `tos_accepted_at` | `TIMESTAMPTZ` | `NULL` | UTC timestamp (`BR-14`). |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `deleted_at` | `TIMESTAMPTZ` | `NULL` | Soft/grace deletion timestamp (`OQ-21`). |

### 3.2 `user_profiles`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `user_id` | `UUID` | `PK`, `FK → users(id) ON DELETE CASCADE` | Strict 1:1 with `users` (`IAM-04`, `ADR-002`). |
| `display_name` | `VARCHAR(120)` | `NOT NULL` | Editable user name (`IAM-04`). |
| `locale` | `VARCHAR(16)` | `NOT NULL DEFAULT 'en-IN'` | Locale-aware formatting (`A-NFR-13`, `OQ-47`). |
| `time_zone` | `VARCHAR(64)` | `NOT NULL DEFAULT 'Asia/Kolkata'` | IANA TZ ID (`BR-14`, `IAM-04`). |
| `preferred_currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR'`, `CHECK (preferred_currency ~ '^[A-Z]{3}$')` | Default `INR` (`DEC-12`), editable (`IAM-04`). |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Optimistic lock. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |

### 3.3 `auth_identities`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `user_id` | `UUID` | `NOT NULL`, `FK → users(id) ON DELETE CASCADE` | — |
| `provider` | `VARCHAR(32)` | `NOT NULL`, `CHECK (provider IN ('LOCAL_PASSWORD','GOOGLE_OIDC'))` | `IAM-01`, `IAM-02`. |
| `provider_subject` | `VARCHAR(255)` | `NOT NULL` | Normalized email for `LOCAL_PASSWORD`, Google OIDC `sub` for `GOOGLE_OIDC`. |
| `password_hash` | `VARCHAR(255)` | `NULL`, `CHECK ((provider = 'LOCAL_PASSWORD' AND password_hash IS NOT NULL) OR (provider <> 'LOCAL_PASSWORD' AND password_hash IS NULL))` | Argon2id/BCrypt hash ONLY; never plaintext (`A-SEC-04`). |
| `verified_ownership` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Enforces verified linking rule (`IAM-02`, `OQ-18`). |
| `last_login_at` | `TIMESTAMPTZ` | `NULL` | UTC. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |
| **Unique constraints** | `uq_auth_identities_provider_sub (provider, provider_subject)`, `uq_auth_identities_user_provider (user_id, provider)` | — | Prevents duplicate provider links. |

### 3.4 `refresh_sessions`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | Exposed as session ID in `GET/DELETE /api/v1/me/sessions` (`IAM-03`). |
| `user_id` | `UUID` | `NOT NULL`, `FK → users(id) ON DELETE CASCADE` | Tenant scope (`BR-01`). |
| `token_family_id` | `UUID` | `NOT NULL` | Groups rotated refresh tokens for replay detection (`ADR-007`). |
| `token_hash` | `CHAR(64)` | `NOT NULL`, `UNIQUE` (`uq_refresh_sessions_hash`) | SHA-256 hash of opaque refresh token; never plaintext. |
| `last_access_jti` | `UUID` | `NULL` | Enables immediate Redis `jti` denylisting on session revocation (`IAM-03`). |
| `user_agent_summary` | `VARCHAR(160)` | `NULL` | Device display label for session management UI. |
| `ip_prefix` | `VARCHAR(64)` | `NULL` | Privacy-minimized network prefix. |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | Rotation expiry (`OQ-03`). |
| `revoked_at` | `TIMESTAMPTZ` | `NULL` | Non-null = revoked (`IAM-03`, `PAC-01`). |
| `revoked_reason` | `VARCHAR(32)` | `NULL`, `CHECK (revoked_reason IN ('USER_LOGOUT','REVOKE_ALL','PASSWORD_RESET','TOKEN_REUSE_DETECTED','ACCOUNT_DELETION'))` | Security auditability. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |

### 3.5 `verification_tokens`
| Column | PostgreSQL Type | Constraints | Notes / Trace |
|---|---|---|---|
| `id` | `UUID` | `PK` | — |
| `user_id` | `UUID` | `NOT NULL`, `FK → users(id) ON DELETE CASCADE` | — |
| `token_type` | `VARCHAR(32)` | `NOT NULL`, `CHECK (token_type IN ('EMAIL_VERIFICATION','PASSWORD_RESET'))` | `IAM-05`. |
| `token_hash` | `CHAR(64)` | `NOT NULL`, `UNIQUE` | SHA-256 hash; raw token sent via email only. |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | Time-limited (`OQ-17`, `PAC-03`). |
| `consumed_at` | `TIMESTAMPTZ` | `NULL` | Single-use enforcement (`IAM-05`). |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC. |

### 3.6 `data_rights_requests` & `data_rights_service_tasks`
- **`data_rights_requests`:** `id UUID PK`, `user_id UUID NOT NULL FK → users(id)`, `request_type VARCHAR(16) NOT NULL CHECK (IN ('EXPORT','DELETION'))`, `status VARCHAR(24) NOT NULL CHECK (IN ('REQUESTED','IN_PROGRESS','COMPLETED','FAILED'))`, `idempotency_key UUID NOT NULL UNIQUE`, `export_format VARCHAR(16) NULL` (`OQ-20`), `export_artifact_ref VARCHAR(512) NULL`, `expires_at TIMESTAMPTZ NULL`, `version BIGINT NOT NULL DEFAULT 0`, `requested_at TIMESTAMPTZ NOT NULL`, `completed_at TIMESTAMPTZ NULL`.
- **`data_rights_service_tasks`:** `id UUID PK`, `request_id UUID NOT NULL FK → data_rights_requests(id) ON DELETE CASCADE`, `target_service VARCHAR(64) NOT NULL`, `status VARCHAR(24) NOT NULL CHECK (IN ('PENDING','COMPLETED','FAILED'))`, `artifact_ref VARCHAR(512) NULL`, `error_code VARCHAR(64) NULL`, `updated_at TIMESTAMPTZ NOT NULL`, `UNIQUE (request_id, target_service)`.
- **Messaging tables:** `outbox_events`, `processed_events` (per [data-modeling-standards.md §4](data-modeling-standards.md#4-standard-messaging-reliability-tables-every-stateful-microservice)).

---

## 4. Query Patterns, Indexing, and Performance

| Index | Columns | Documented Query Pattern Served |
|---|---|---|
| `uq_users_email_active` | `LOWER(email)` *(partial `WHERE deleted_at IS NULL`)* | Email/password login & duplicate registration check (`IAM-01`). |
| `idx_auth_identities_user` | `(user_id, provider)` | Account settings & identity-linking check (`IAM-02`). |
| `idx_refresh_sessions_user_active` | `(user_id, expires_at DESC)` *(partial `WHERE revoked_at IS NULL`)* | List active sessions & revoke-all (`IAM-03`, `PAC-01`). |
| `idx_refresh_sessions_family` | `(token_family_id)` | Family-wide revocation on refresh token replay detection. |
| `idx_verification_tokens_user_type` | `(user_id, token_type, created_at DESC)` | Invalidate prior unused reset/verification tokens when issuing a new one. |
| `idx_data_rights_user_req` | `(user_id, requested_at DESC)` | Check active/historical export or deletion requests (`IAM-06`). |

- **Partitioning:** Not justified (user & session volume remains small; expired `refresh_sessions` and `verification_tokens` pruned via scheduled retention job per `OQ-22`).
- **Unresolved Decisions (`OQ-03`, `OQ-17`, `OQ-18`, `OQ-20`, `OQ-21`, `OQ-23`):** Refresh token TTL, password complexity/lockout count, Google linking UX, export format/packaging, deletion grace period & hard-delete timing, and platform ToS versioning remain pending Security/Legal/PO sign-off.
