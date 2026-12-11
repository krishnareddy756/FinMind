-- FinMind M3 Token Vault, OAuth 2.1 PKCE State & Centralized Audit Store (consent_audit_db)
-- Approved 11 Dec 2026: ADR-008 (Gate 1), PF-04/DMD-016 (Gate 2), DMD-006/OQ-54 (Gate 3)

CREATE TABLE encrypted_token_secrets (
    connection_id            UUID         NOT NULL,
    user_id                  UUID         NOT NULL,
    kms_key_id               VARCHAR(256) NOT NULL,
    encrypted_dek            BYTEA        NOT NULL,
    access_token_ciphertext  BYTEA        NOT NULL,
    access_token_iv          BYTEA        NOT NULL,
    refresh_token_ciphertext BYTEA        NULL,
    refresh_token_iv         BYTEA        NULL,
    access_token_expires_at  TIMESTAMPTZ  NULL,
    refresh_token_expires_at TIMESTAMPTZ  NULL,
    rotation_count           INTEGER      NOT NULL DEFAULT 0,
    last_rotated_at          TIMESTAMPTZ  NULL,
    created_at               TIMESTAMPTZ  NOT NULL,
    updated_at               TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_encrypted_token_secrets PRIMARY KEY (connection_id),
    CONSTRAINT fk_token_secrets_connection FOREIGN KEY (connection_id)
        REFERENCES external_connections (id) ON DELETE CASCADE,
    CONSTRAINT ck_token_secrets_access_iv_len CHECK (octet_length(access_token_iv) = 12),
    CONSTRAINT ck_token_secrets_refresh_iv_len CHECK (
        refresh_token_iv IS NULL OR octet_length(refresh_token_iv) = 12
    ),
    CONSTRAINT ck_token_secrets_refresh_pair CHECK (
        (refresh_token_ciphertext IS NULL AND refresh_token_iv IS NULL)
        OR (refresh_token_ciphertext IS NOT NULL AND refresh_token_iv IS NOT NULL)
    ),
    CONSTRAINT ck_token_secrets_rotation_nonneg CHECK (rotation_count >= 0)
);

CREATE INDEX idx_encrypted_token_secrets_user
    ON encrypted_token_secrets (user_id, connection_id);

CREATE TABLE oauth_auth_states (
    state_hash              CHAR(64)     NOT NULL,
    user_id                 UUID         NOT NULL,
    consent_record_id       UUID         NOT NULL,
    provider_code           VARCHAR(48)  NOT NULL,
    kms_key_id              VARCHAR(256) NOT NULL,
    encrypted_dek           BYTEA        NOT NULL,
    encrypted_code_verifier BYTEA        NOT NULL,
    code_verifier_iv        BYTEA        NOT NULL,
    redirect_uri            VARCHAR(512) NOT NULL,
    return_path             VARCHAR(128) NULL,
    expires_at              TIMESTAMPTZ  NOT NULL,
    consumed_at             TIMESTAMPTZ  NULL,
    created_at              TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_oauth_auth_states PRIMARY KEY (state_hash),
    CONSTRAINT fk_oauth_states_consent FOREIGN KEY (consent_record_id)
        REFERENCES consent_records (id) ON DELETE CASCADE,
    CONSTRAINT ck_oauth_states_provider CHECK (provider_code IN ('INDMONEY_MCP')),
    CONSTRAINT ck_oauth_states_verifier_iv_len CHECK (octet_length(code_verifier_iv) = 12)
);

CREATE INDEX idx_oauth_auth_states_expires
    ON oauth_auth_states (expires_at)
    WHERE consumed_at IS NULL;

CREATE TABLE audit_events (
    id                UUID         NOT NULL,
    user_id           UUID         NULL,
    actor_type        VARCHAR(24)  NOT NULL,
    source_service    VARCHAR(48)  NOT NULL,
    action            VARCHAR(96)  NOT NULL,
    resource_type     VARCHAR(64)  NOT NULL,
    resource_id       VARCHAR(128) NULL,
    outcome           VARCHAR(16)  NOT NULL,
    correlation_id    UUID         NOT NULL,
    redacted_metadata JSONB        NOT NULL DEFAULT '{}'::jsonb,
    occurred_at       TIMESTAMPTZ  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_audit_events PRIMARY KEY (id),
    CONSTRAINT ck_audit_events_actor CHECK (actor_type IN ('USER', 'SYSTEM', 'EXTERNAL_WEBHOOK')),
    CONSTRAINT ck_audit_events_outcome CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILURE'))
);

CREATE INDEX idx_audit_events_user_occurred
    ON audit_events (user_id, occurred_at DESC, id DESC);

CREATE INDEX idx_audit_events_correlation
    ON audit_events (correlation_id);
