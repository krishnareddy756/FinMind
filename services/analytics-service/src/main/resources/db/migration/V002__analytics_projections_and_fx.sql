-- M5 Analytics Service Projections, Period Financial Summaries, and Sourced FX Snapshots
-- (analytics-service-data-model.md §3.1, §3.2, §3.4 — strict DB-per-service ownership, zero cross-DB access)

CREATE TABLE fx_rate_snapshots (
    id             UUID           NOT NULL,
    base_currency  CHAR(3)        NOT NULL,
    quote_currency CHAR(3)        NOT NULL,
    exchange_rate  NUMERIC(18, 8) NOT NULL,
    rate_source    VARCHAR(64)    NOT NULL,
    effective_at   TIMESTAMPTZ    NOT NULL,
    retrieved_at   TIMESTAMPTZ    NOT NULL,
    created_at     TIMESTAMPTZ    NOT NULL,
    CONSTRAINT pk_fx_rate_snapshots PRIMARY KEY (id),
    CONSTRAINT uq_fx_rate_pair_source_effective UNIQUE (base_currency, quote_currency, rate_source, effective_at),
    CONSTRAINT ck_fx_base_iso CHECK (base_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_fx_quote_iso CHECK (quote_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_fx_distinct_pair CHECK (base_currency <> quote_currency),
    CONSTRAINT ck_fx_rate_positive CHECK (exchange_rate > 0)
);

CREATE INDEX idx_fx_rates_pair_effective
    ON fx_rate_snapshots (base_currency, quote_currency, effective_at DESC);

CREATE TABLE dashboard_projections (
    id                      UUID        NOT NULL,
    user_id                 UUID        NOT NULL,
    period_key              VARCHAR(32) NOT NULL,
    reporting_currency      CHAR(3)     NOT NULL DEFAULT 'INR',
    expense_source_status   VARCHAR(24) NOT NULL,
    portfolio_source_status VARCHAR(24) NOT NULL,
    is_partial              BOOLEAN     NOT NULL DEFAULT TRUE,
    widget_payload          JSONB       NOT NULL,
    expense_as_of           TIMESTAMPTZ NULL,
    portfolio_as_of         TIMESTAMPTZ NULL,
    version                 BIGINT      NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ NOT NULL,
    updated_at              TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_dashboard_projections PRIMARY KEY (id),
    CONSTRAINT uq_dash_proj_user_period_curr UNIQUE (user_id, period_key, reporting_currency),
    CONSTRAINT ck_dash_proj_currency_iso CHECK (reporting_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_dash_proj_expense_status CHECK (
        expense_source_status IN ('AVAILABLE', 'EMPTY', 'UNAVAILABLE')
    ),
    CONSTRAINT ck_dash_proj_portfolio_status CHECK (
        portfolio_source_status IN ('AVAILABLE', 'STALE', 'DISCONNECTED', 'UNAVAILABLE')
    )
);

CREATE TABLE period_financial_summaries (
    id                  UUID           NOT NULL,
    user_id             UUID           NOT NULL,
    period_start        DATE           NOT NULL,
    period_end          DATE           NOT NULL,
    reporting_currency  CHAR(3)        NOT NULL DEFAULT 'INR',
    total_income        NUMERIC(19, 4) NOT NULL DEFAULT 0,
    total_expenses      NUMERIC(19, 4) NOT NULL DEFAULT 0,
    total_refunds       NUMERIC(19, 4) NOT NULL DEFAULT 0,
    total_transfers     NUMERIC(19, 4) NOT NULL DEFAULT 0,
    total_investments   NUMERIC(19, 4) NOT NULL DEFAULT 0,
    net_cash_flow       NUMERIC(19, 4) NOT NULL,
    savings_amount      NUMERIC(19, 4) NOT NULL,
    savings_rate_pct    NUMERIC(10, 4) NULL,
    is_period_complete  BOOLEAN        NOT NULL,
    coverage_disclosure VARCHAR(255)   NULL,
    formula_version     VARCHAR(32)    NOT NULL,
    excluded_types_json JSONB          NOT NULL,
    fx_rate_snapshot_id UUID           NULL,
    computed_at         TIMESTAMPTZ    NOT NULL,
    CONSTRAINT pk_period_financial_summaries PRIMARY KEY (id),
    CONSTRAINT fk_period_summary_fx FOREIGN KEY (fx_rate_snapshot_id)
        REFERENCES fx_rate_snapshots (id),
    CONSTRAINT uq_period_summary_user_range UNIQUE (
        user_id, period_start, period_end, reporting_currency, formula_version
    ),
    CONSTRAINT ck_period_summary_dates CHECK (period_end >= period_start),
    CONSTRAINT ck_period_summary_currency_iso CHECK (reporting_currency ~ '^[A-Z]{3}$')
);

CREATE INDEX idx_period_summary_user_dates
    ON period_financial_summaries (user_id, period_start DESC, period_end DESC);
