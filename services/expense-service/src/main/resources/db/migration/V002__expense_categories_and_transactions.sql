-- M4 Expense Service Core Ledger: Categories and 5-Type Authoritative Transactions (DEC-12, DEC-13, EXP-01..03, EXP-07, EXP-12)
-- Strict DB-per-service ownership; ZERO cross-database foreign keys.

CREATE TABLE categories (
    id            UUID         NOT NULL,
    user_id       UUID         NULL,
    name          VARCHAR(80)  NOT NULL,
    category_type VARCHAR(24)  NOT NULL,
    is_system     BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    deleted_at    TIMESTAMPTZ  NULL,
    CONSTRAINT pk_categories PRIMARY KEY (id),
    CONSTRAINT ck_categories_type CHECK (
        category_type IN ('EXPENSE', 'INCOME', 'TRANSFER', 'INVESTMENT', 'GENERAL')
    ),
    CONSTRAINT ck_categories_system_scope CHECK (
        (is_system = TRUE AND user_id IS NULL) OR (is_system = FALSE AND user_id IS NOT NULL)
    )
);

CREATE UNIQUE INDEX uq_categories_system_name
    ON categories (LOWER(name), category_type)
    WHERE is_system = TRUE;

CREATE UNIQUE INDEX uq_categories_user_name
    ON categories (user_id, LOWER(name), category_type)
    WHERE is_system = FALSE AND deleted_at IS NULL;

CREATE INDEX idx_categories_user_active
    ON categories (user_id, category_type)
    WHERE deleted_at IS NULL;

CREATE TABLE import_batches (
    id                      UUID         NOT NULL,
    user_id                 UUID         NOT NULL,
    file_format             VARCHAR(16)  NOT NULL,
    original_filename       VARCHAR(255) NOT NULL,
    file_size_bytes         BIGINT       NOT NULL,
    file_sha256             CHAR(64)     NOT NULL,
    sheet_name              VARCHAR(128) NULL,
    detected_headers        JSONB        NOT NULL DEFAULT '[]'::jsonb,
    column_mapping          JSONB        NOT NULL DEFAULT '{}'::jsonb,
    locale_used             VARCHAR(16)  NOT NULL DEFAULT 'en-IN',
    raw_csv_content         TEXT         NULL,
    status                  VARCHAR(24)  NOT NULL,
    total_rows              INTEGER      NOT NULL DEFAULT 0,
    accepted_rows           INTEGER      NOT NULL DEFAULT 0,
    rejected_rows           INTEGER      NOT NULL DEFAULT 0,
    duplicate_rows          INTEGER      NOT NULL DEFAULT 0,
    committed_count         INTEGER      NOT NULL DEFAULT 0,
    skipped_duplicate_count INTEGER      NOT NULL DEFAULT 0,
    idempotency_key         UUID         NULL,
    version                 BIGINT       NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ  NOT NULL,
    updated_at              TIMESTAMPTZ  NOT NULL,
    committed_at            TIMESTAMPTZ  NULL,
    CONSTRAINT pk_import_batches PRIMARY KEY (id),
    CONSTRAINT uq_import_batches_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT ck_import_batches_format CHECK (file_format IN ('CSV', 'XLSX')),
    CONSTRAINT ck_import_batches_size CHECK (file_size_bytes > 0),
    CONSTRAINT ck_import_batches_status CHECK (
        status IN ('UPLOADED', 'MAPPED', 'PREVIEW_READY', 'COMMITTED', 'CANCELLED', 'FAILED')
    ),
    CONSTRAINT ck_import_batches_counts CHECK (
        total_rows >= 0 AND accepted_rows >= 0 AND rejected_rows >= 0 AND duplicate_rows >= 0
            AND committed_count >= 0 AND skipped_duplicate_count >= 0
    )
);

CREATE INDEX idx_import_batches_user_created
    ON import_batches (user_id, created_at DESC, id DESC);

CREATE TABLE transactions (
    id                     UUID           NOT NULL,
    user_id                UUID           NOT NULL,
    tx_type                VARCHAR(32)    NOT NULL,
    amount                 NUMERIC(19, 4) NOT NULL,
    currency               CHAR(3)        NOT NULL DEFAULT 'INR',
    transaction_date       DATE           NOT NULL,
    category_id            UUID           NOT NULL,
    merchant               VARCHAR(160)   NULL,
    note                   VARCHAR(500)   NULL,
    source_type            VARCHAR(24)    NOT NULL DEFAULT 'MANUAL',
    import_batch_id        UUID           NULL,
    related_transaction_id UUID           NULL,
    investment_symbol_ref  VARCHAR(64)    NULL,
    external_source_ref    VARCHAR(128)   NULL,
    dedup_fingerprint      CHAR(64)       NULL,
    idempotency_key        UUID           NULL,
    version                BIGINT         NOT NULL DEFAULT 0,
    created_at             TIMESTAMPTZ    NOT NULL,
    updated_at             TIMESTAMPTZ    NOT NULL,
    deleted_at             TIMESTAMPTZ    NULL,
    CONSTRAINT pk_transactions PRIMARY KEY (id),
    CONSTRAINT fk_transactions_category FOREIGN KEY (category_id)
        REFERENCES categories (id) ON DELETE RESTRICT,
    CONSTRAINT fk_transactions_import_batch FOREIGN KEY (import_batch_id)
        REFERENCES import_batches (id) ON DELETE SET NULL,
    CONSTRAINT fk_transactions_related FOREIGN KEY (related_transaction_id)
        REFERENCES transactions (id) ON DELETE SET NULL,
    CONSTRAINT ck_transactions_type CHECK (
        tx_type IN ('INCOME', 'EXPENSE', 'TRANSFER', 'REFUND', 'INVESTMENT_CONTRIBUTION')
    ),
    CONSTRAINT ck_transactions_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_transactions_currency_iso CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_transactions_source_type CHECK (
        source_type IN ('MANUAL', 'CSV_IMPORT', 'EXCEL_IMPORT', 'AUTO_AGGREGATOR')
    ),
    CONSTRAINT ck_transactions_not_self_related CHECK (
        related_transaction_id IS NULL OR related_transaction_id <> id
    )
);

CREATE INDEX idx_tx_user_date_id
    ON transactions (user_id, transaction_date DESC, id DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_tx_user_type_date
    ON transactions (user_id, tx_type, transaction_date DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_tx_user_cat_date
    ON transactions (user_id, category_id, transaction_date DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_tx_user_dedup
    ON transactions (user_id, dedup_fingerprint)
    WHERE deleted_at IS NULL AND dedup_fingerprint IS NOT NULL;

CREATE INDEX idx_tx_user_batch
    ON transactions (user_id, import_batch_id)
    WHERE import_batch_id IS NOT NULL;

CREATE UNIQUE INDEX uq_tx_user_idempotency
    ON transactions (user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
