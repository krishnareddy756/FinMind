-- =============================================================================
-- FinMind Identity Service — Core Domain & Data Rights Tables (identity_db)
-- Authoritative specification: docs/data-models/identity-service-data-model.md
-- Policy-agnostic schema: zero hardcoded token TTLs, password rules, or lockout thresholds.
-- =============================================================================

CREATE TABLE users (
    id                    UUID         NOT NULL,
    email                 VARCHAR(320) NOT NULL,
    email_verified        BOOLEAN      NOT NULL DEFAULT FALSE,
    account_status        VARCHAR(32)  NOT NULL,
    failed_login_attempts INTEGER      NOT NULL DEFAULT 0,
    locked_until          TIMESTAMPTZ  NULL,
    tos_version           VARCHAR(32)  NULL,
    tos_accepted_at       TIMESTAMPTZ  NULL,
    version               BIGINT       NOT NULL DEFAULT 0,
    created_at            TIMESTAMPTZ  NOT NULL,
    updated_at            TIMESTAMPTZ  NOT NULL,
    deleted_at            TIMESTAMPTZ  NULL,
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT ck_users_account_status CHECK (
        account_status IN ('PENDING_VERIFICATION', 'ACTIVE', 'LOCKED', 'DELETION_PENDING', 'DELETED')
    ),
    CONSTRAINT ck_users_failed_login_attempts_nonneg CHECK (failed_login_attempts >= 0)
);

CREATE UNIQUE INDEX uq_users_email_active
    ON users (LOWER(email))
    WHERE deleted_at IS NULL;

CREATE TABLE user_profiles (
    user_id            UUID         NOT NULL,
    display_name       VARCHAR(120) NOT NULL,
    locale             VARCHAR(16)  NOT NULL DEFAULT 'en-IN',
    time_zone          VARCHAR(64)  NOT NULL DEFAULT 'Asia/Kolkata',
    preferred_currency CHAR(3)      NOT NULL DEFAULT 'INR',
    version            BIGINT       NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_user_profiles PRIMARY KEY (user_id),
    CONSTRAINT fk_user_profiles_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_user_profiles_currency_iso CHECK (preferred_currency ~ '^[A-Z]{3}$')
);

CREATE TABLE auth_identities (
    id                 UUID         NOT NULL,
    user_id            UUID         NOT NULL,
    provider           VARCHAR(32)  NOT NULL,
    provider_subject   VARCHAR(255) NOT NULL,
    password_hash      VARCHAR(255) NULL,
    verified_ownership BOOLEAN      NOT NULL DEFAULT FALSE,
    last_login_at      TIMESTAMPTZ  NULL,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_auth_identities PRIMARY KEY (id),
    CONSTRAINT fk_auth_identities_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_auth_identities_provider_sub UNIQUE (provider, provider_subject),
    CONSTRAINT uq_auth_identities_user_provider UNIQUE (user_id, provider),
    CONSTRAINT ck_auth_identities_provider CHECK (provider IN ('LOCAL_PASSWORD', 'GOOGLE_OIDC')),
    CONSTRAINT ck_auth_identities_password_hash CHECK (
        (provider = 'LOCAL_PASSWORD' AND password_hash IS NOT NULL)
        OR (provider <> 'LOCAL_PASSWORD' AND password_hash IS NULL)
    )
);

CREATE INDEX idx_auth_identities_user
    ON auth_identities (user_id, provider);

CREATE TABLE refresh_sessions (
    id                 UUID         NOT NULL,
    user_id            UUID         NOT NULL,
    token_family_id    UUID         NOT NULL,
    token_hash         CHAR(64)     NOT NULL,
    last_access_jti    UUID         NULL,
    user_agent_summary VARCHAR(160) NULL,
    ip_prefix          VARCHAR(64)  NULL,
    expires_at         TIMESTAMPTZ  NOT NULL,
    revoked_at         TIMESTAMPTZ  NULL,
    revoked_reason     VARCHAR(32)  NULL,
    created_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_refresh_sessions PRIMARY KEY (id),
    CONSTRAINT fk_refresh_sessions_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_refresh_sessions_hash UNIQUE (token_hash),
    CONSTRAINT ck_refresh_sessions_revoked_reason CHECK (
        revoked_reason IS NULL
        OR revoked_reason IN (
            'USER_LOGOUT',
            'REVOKE_ALL',
            'PASSWORD_RESET',
            'TOKEN_REUSE_DETECTED',
            'ACCOUNT_DELETION'
        )
    )
);

CREATE INDEX idx_refresh_sessions_user_active
    ON refresh_sessions (user_id, expires_at DESC)
    WHERE revoked_at IS NULL;

CREATE INDEX idx_refresh_sessions_family
    ON refresh_sessions (token_family_id);

CREATE TABLE verification_tokens (
    id          UUID        NOT NULL,
    user_id     UUID        NOT NULL,
    token_type  VARCHAR(32) NOT NULL,
    token_hash  CHAR(64)    NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_verification_tokens PRIMARY KEY (id),
    CONSTRAINT fk_verification_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_verification_tokens_hash UNIQUE (token_hash),
    CONSTRAINT ck_verification_tokens_type CHECK (token_type IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET'))
);

CREATE INDEX idx_verification_tokens_user_type
    ON verification_tokens (user_id, token_type, created_at DESC);

CREATE TABLE data_rights_requests (
    id                  UUID         NOT NULL,
    user_id             UUID         NOT NULL,
    request_type        VARCHAR(16)  NOT NULL,
    status              VARCHAR(24)  NOT NULL,
    idempotency_key     UUID         NOT NULL,
    export_format       VARCHAR(16)  NULL,
    export_artifact_ref VARCHAR(512) NULL,
    expires_at          TIMESTAMPTZ  NULL,
    version             BIGINT       NOT NULL DEFAULT 0,
    requested_at        TIMESTAMPTZ  NOT NULL,
    completed_at        TIMESTAMPTZ  NULL,
    CONSTRAINT pk_data_rights_requests PRIMARY KEY (id),
    CONSTRAINT fk_data_rights_requests_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_data_rights_requests_idempotency UNIQUE (idempotency_key),
    CONSTRAINT ck_data_rights_requests_type CHECK (request_type IN ('EXPORT', 'DELETION')),
    CONSTRAINT ck_data_rights_requests_status CHECK (
        status IN ('REQUESTED', 'IN_PROGRESS', 'COMPLETED', 'FAILED')
    )
);

CREATE INDEX idx_data_rights_user_req
    ON data_rights_requests (user_id, requested_at DESC);

CREATE TABLE data_rights_service_tasks (
    id             UUID         NOT NULL,
    request_id     UUID         NOT NULL,
    target_service VARCHAR(64)  NOT NULL,
    status         VARCHAR(24)  NOT NULL,
    artifact_ref   VARCHAR(512) NULL,
    error_code     VARCHAR(64)  NULL,
    updated_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_data_rights_service_tasks PRIMARY KEY (id),
    CONSTRAINT fk_data_rights_tasks_req FOREIGN KEY (request_id)
        REFERENCES data_rights_requests (id) ON DELETE CASCADE,
    CONSTRAINT uq_data_rights_tasks_req_svc UNIQUE (request_id, target_service),
    CONSTRAINT ck_data_rights_tasks_status CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED'))
);
