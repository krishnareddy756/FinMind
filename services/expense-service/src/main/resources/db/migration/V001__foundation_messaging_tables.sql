-- Approved Phase 2 standard local transactional messaging tables (data-modeling-standards.md §4, DMD-007)
-- Domain tables belong to M2-M9 per database-migration-strategy.md.

CREATE TABLE outbox_events (
    id              UUID         NOT NULL,
    aggregate_type  VARCHAR(64)  NOT NULL,
    aggregate_id    UUID         NOT NULL,
    event_type      VARCHAR(128) NOT NULL,
    routing_key     VARCHAR(128) NOT NULL,
    schema_version  VARCHAR(16)  NOT NULL,
    correlation_id  UUID         NOT NULL,
    user_id         UUID         NULL,
    payload         JSONB        NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    retry_count     INTEGER      NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ  NOT NULL,
    published_at    TIMESTAMPTZ  NULL,
    CONSTRAINT pk_outbox_events PRIMARY KEY (id),
    CONSTRAINT ck_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    CONSTRAINT ck_outbox_events_retry_nonneg CHECK (retry_count >= 0)
);

CREATE INDEX idx_outbox_events_pending
    ON outbox_events (created_at)
    WHERE status = 'PENDING';

CREATE TABLE processed_events (
    event_id       UUID         NOT NULL,
    event_type     VARCHAR(128) NOT NULL,
    consumer_name  VARCHAR(64)  NOT NULL,
    correlation_id UUID         NOT NULL,
    processed_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_processed_events PRIMARY KEY (event_id)
);
