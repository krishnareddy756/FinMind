-- FinMind Consent Governance Core Tables (consent_audit_db)
-- Authoritative baseline: docs/data-models/consent-service-data-model.md (IAM-07, BR-01, BR-02, BR-03, MCP-03, AC-07, AC-18)
-- Note: encrypted_token_secrets, oauth_auth_states, audit_events, and DB-role REVOKE UPDATE/DELETE grants
-- belong to the ADR-008 / PF-04 (DMD-016) / DMD-006 approval gate migration (V003).

CREATE TABLE consent_records (
    id              UUID         NOT NULL,
    user_id         UUID         NOT NULL,
    provider_code   VARCHAR(48)  NOT NULL,
    purpose         VARCHAR(64)  NOT NULL,
    consent_version VARCHAR(32)  NOT NULL,
    granted_scopes  JSONB        NOT NULL,
    status          VARCHAR(24)  NOT NULL,
    idempotency_key UUID         NULL,
    granted_at      TIMESTAMPTZ  NOT NULL,
    expires_at      TIMESTAMPTZ  NULL,
    revoked_at      TIMESTAMPTZ  NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_consent_records PRIMARY KEY (id),
    CONSTRAINT ck_consent_records_provider CHECK (provider_code IN ('INDMONEY_MCP')),
    CONSTRAINT ck_consent_records_purpose CHECK (purpose IN ('PORTFOLIO_READ_ONLY')),
    CONSTRAINT ck_consent_records_status CHECK (status IN ('ACTIVE', 'EXPIRED', 'REVOKED')),
    CONSTRAINT ck_consent_records_scopes_readonly CHECK (
        jsonb_typeof(granted_scopes) = 'array'
        AND jsonb_array_length(granted_scopes) > 0
        AND NOT (granted_scopes ? 'insights:write')
    )
);

CREATE UNIQUE INDEX uq_consent_active_user_provider
    ON consent_records (user_id, provider_code, purpose)
    WHERE status = 'ACTIVE';

CREATE UNIQUE INDEX uq_consent_user_idempotency
    ON consent_records (user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX idx_consent_records_user_provider
    ON consent_records (user_id, provider_code, status);

CREATE TABLE consent_history (
    id                UUID         NOT NULL,
    consent_record_id UUID         NOT NULL,
    user_id           UUID         NOT NULL,
    event_action      VARCHAR(32)  NOT NULL,
    consent_version   VARCHAR(32)  NOT NULL,
    scopes_snapshot   JSONB        NOT NULL,
    actor_type        VARCHAR(24)  NOT NULL,
    correlation_id    UUID         NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_consent_history PRIMARY KEY (id),
    CONSTRAINT fk_consent_history_record FOREIGN KEY (consent_record_id)
        REFERENCES consent_records (id) ON DELETE RESTRICT,
    CONSTRAINT ck_consent_history_action CHECK (
        event_action IN (
            'GRANTED',
            'SCOPE_RENEWED',
            'EXPIRED',
            'REVOKED_BY_USER',
            'REVOKED_BY_PROVIDER',
            'REVOKED_ACCOUNT_DELETION'
        )
    ),
    CONSTRAINT ck_consent_history_actor CHECK (actor_type IN ('USER', 'SYSTEM', 'PROVIDER'))
);

CREATE INDEX idx_consent_history_user_time
    ON consent_history (user_id, created_at DESC, id DESC);

CREATE TABLE external_connections (
    id                     UUID         NOT NULL,
    user_id                UUID         NOT NULL,
    consent_record_id      UUID         NOT NULL,
    provider_code          VARCHAR(48)  NOT NULL,
    provider_account_ref   VARCHAR(128) NULL,
    status                 VARCHAR(24)  NOT NULL,
    provider_revoke_status VARCHAR(24)  NOT NULL DEFAULT 'NOT_APPLICABLE',
    last_error_code        VARCHAR(64)  NULL,
    connected_at           TIMESTAMPTZ  NULL,
    last_token_refresh_at  TIMESTAMPTZ  NULL,
    disconnected_at        TIMESTAMPTZ  NULL,
    version                BIGINT       NOT NULL DEFAULT 0,
    created_at             TIMESTAMPTZ  NOT NULL,
    updated_at             TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_external_connections PRIMARY KEY (id),
    CONSTRAINT fk_external_connections_consent FOREIGN KEY (consent_record_id)
        REFERENCES consent_records (id) ON DELETE RESTRICT,
    CONSTRAINT ck_external_connections_provider CHECK (provider_code IN ('INDMONEY_MCP')),
    CONSTRAINT ck_external_connections_status CHECK (
        status IN ('PENDING_AUTH', 'CONNECTED', 'REFRESH_REQUIRED', 'REVOKED', 'ERROR')
    ),
    CONSTRAINT ck_external_connections_revoke_status CHECK (
        provider_revoke_status IN ('NOT_APPLICABLE', 'PENDING', 'REVOKED', 'FAILED_RETRYING')
    )
);

CREATE UNIQUE INDEX uq_external_connections_active
    ON external_connections (user_id, provider_code)
    WHERE status IN ('PENDING_AUTH', 'CONNECTED', 'REFRESH_REQUIRED');

CREATE INDEX idx_external_connections_user_status
    ON external_connections (user_id, status);
