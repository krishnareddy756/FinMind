-- M5 Expense Service Monthly Informational Budgets (EXP-09, DEC-12, OQ-33)
-- Owned exclusively by expense_db; zero cross-database foreign keys.

CREATE TABLE budgets (
    id               UUID           NOT NULL,
    user_id          UUID           NOT NULL,
    category_id      UUID           NULL,
    period_ym        CHAR(7)        NOT NULL,
    limit_amount     NUMERIC(19, 4) NOT NULL,
    currency         CHAR(3)        NOT NULL DEFAULT 'INR',
    rollover_enabled BOOLEAN        NOT NULL DEFAULT FALSE,
    idempotency_key  UUID           NULL,
    version          BIGINT         NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ    NOT NULL,
    updated_at       TIMESTAMPTZ    NOT NULL,
    deleted_at       TIMESTAMPTZ    NULL,
    CONSTRAINT pk_budgets PRIMARY KEY (id),
    CONSTRAINT fk_budgets_category FOREIGN KEY (category_id)
        REFERENCES categories (id) ON DELETE RESTRICT,
    CONSTRAINT ck_budgets_period_ym CHECK (
        period_ym ~ '^\d{4}-(0[1-9]|1[0-2])$'
    ),
    CONSTRAINT ck_budgets_limit_positive CHECK (limit_amount > 0),
    CONSTRAINT ck_budgets_currency_iso CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE UNIQUE INDEX uq_budgets_user_cat_period
    ON budgets (user_id, category_id, period_ym)
    WHERE category_id IS NOT NULL AND deleted_at IS NULL;

CREATE UNIQUE INDEX uq_budgets_user_overall_period
    ON budgets (user_id, period_ym)
    WHERE category_id IS NULL AND deleted_at IS NULL;

CREATE UNIQUE INDEX uq_budgets_user_idempotency
    ON budgets (user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX idx_budgets_user_period
    ON budgets (user_id, period_ym)
    WHERE deleted_at IS NULL;
