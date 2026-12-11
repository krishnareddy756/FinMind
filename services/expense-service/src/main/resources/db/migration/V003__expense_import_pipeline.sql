-- M4 Expense Service Two-Step CSV Import Staging, Validation Errors, and Deduplication Rules (EXP-04, EXP-06, BR-07, BR-08)

CREATE TABLE import_staged_rows (
    id                   UUID           NOT NULL,
    import_batch_id      UUID           NOT NULL,
    user_id              UUID           NOT NULL,
    row_number           INTEGER        NOT NULL,
    row_status           VARCHAR(24)    NOT NULL,
    resolution_action    VARCHAR(24)    NULL,
    duplicate_of_tx_id   UUID           NULL,
    parsed_tx_type       VARCHAR(32)    NULL,
    parsed_amount        NUMERIC(19, 4) NULL,
    parsed_currency      CHAR(3)        NULL,
    parsed_date          DATE           NULL,
    parsed_category_id   UUID           NULL,
    parsed_category_name VARCHAR(80)    NULL,
    parsed_merchant      VARCHAR(160)   NULL,
    parsed_note          VARCHAR(500)   NULL,
    dedup_fingerprint    CHAR(64)       NULL,
    raw_row_data         JSONB          NOT NULL,
    created_at           TIMESTAMPTZ    NOT NULL,
    CONSTRAINT pk_import_staged_rows PRIMARY KEY (id),
    CONSTRAINT fk_staged_rows_batch FOREIGN KEY (import_batch_id)
        REFERENCES import_batches (id) ON DELETE CASCADE,
    CONSTRAINT fk_staged_rows_duplicate_tx FOREIGN KEY (duplicate_of_tx_id)
        REFERENCES transactions (id) ON DELETE SET NULL,
    CONSTRAINT fk_staged_rows_category FOREIGN KEY (parsed_category_id)
        REFERENCES categories (id) ON DELETE SET NULL,
    CONSTRAINT uq_staged_rows_batch_row_number UNIQUE (import_batch_id, row_number),
    CONSTRAINT ck_staged_rows_row_number CHECK (row_number > 0),
    CONSTRAINT ck_staged_rows_status CHECK (
        row_status IN ('ACCEPTED', 'REJECTED', 'DUPLICATE_CANDIDATE', 'COMMITTED')
    ),
    CONSTRAINT ck_staged_rows_resolution CHECK (
        resolution_action IS NULL OR resolution_action IN ('IMPORT', 'SKIP_DUPLICATE', 'KEEP_BOTH')
    )
);

CREATE INDEX idx_staged_rows_batch_status
    ON import_staged_rows (import_batch_id, row_status, row_number);

CREATE TABLE import_validation_errors (
    id              UUID         NOT NULL,
    staged_row_id   UUID         NOT NULL,
    import_batch_id UUID         NOT NULL,
    field_name      VARCHAR(64)  NOT NULL,
    error_code      VARCHAR(48)  NOT NULL,
    error_message   VARCHAR(300) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_import_validation_errors PRIMARY KEY (id),
    CONSTRAINT fk_validation_errors_row FOREIGN KEY (staged_row_id)
        REFERENCES import_staged_rows (id) ON DELETE CASCADE,
    CONSTRAINT fk_validation_errors_batch FOREIGN KEY (import_batch_id)
        REFERENCES import_batches (id) ON DELETE CASCADE
);

CREATE INDEX idx_validation_errors_batch_row
    ON import_validation_errors (import_batch_id, staged_row_id);

CREATE TABLE duplicate_match_rules (
    id                        UUID        NOT NULL,
    user_id                   UUID        NULL,
    match_date                BOOLEAN     NOT NULL DEFAULT TRUE,
    date_tolerance_days       INTEGER     NOT NULL DEFAULT 0,
    match_amount              BOOLEAN     NOT NULL DEFAULT TRUE,
    match_merchant_normalized BOOLEAN     NOT NULL DEFAULT TRUE,
    is_active                 BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at                TIMESTAMPTZ NOT NULL,
    updated_at                TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_duplicate_match_rules PRIMARY KEY (id),
    CONSTRAINT ck_duplicate_match_tolerance CHECK (date_tolerance_days BETWEEN 0 AND 7)
);

CREATE UNIQUE INDEX uq_duplicate_match_rules_platform_default
    ON duplicate_match_rules ((user_id IS NULL))
    WHERE user_id IS NULL AND is_active = TRUE;
