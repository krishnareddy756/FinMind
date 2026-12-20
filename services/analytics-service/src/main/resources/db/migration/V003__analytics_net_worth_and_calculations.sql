-- M5 Analytics Service Partial Net Worth Snapshots and Audited Calculation Runs
-- (analytics-service-data-model.md §3.3, §3.4 — enforces BR-05 PARTIAL completeness and BR-15 FX provenance at DB level)

CREATE TABLE net_worth_snapshots (
    id                  UUID           NOT NULL,
    user_id             UUID           NOT NULL,
    snapshot_date       DATE           NOT NULL,
    reporting_currency  CHAR(3)        NOT NULL DEFAULT 'INR',
    completeness_status VARCHAR(16)    NOT NULL,
    missing_categories  JSONB          NOT NULL,
    total_assets        NUMERIC(19, 4) NULL,
    total_liabilities   NUMERIC(19, 4) NULL,
    net_worth_amount    NUMERIC(19, 4) NULL,
    computed_at         TIMESTAMPTZ    NOT NULL,
    created_at          TIMESTAMPTZ    NOT NULL,
    CONSTRAINT pk_net_worth_snapshots PRIMARY KEY (id),
    CONSTRAINT ck_nw_snapshots_currency_iso CHECK (reporting_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_nw_snapshots_completeness CHECK (
        completeness_status IN ('PARTIAL', 'COMPLETE')
    )
);

CREATE INDEX idx_nw_snapshots_user_date
    ON net_worth_snapshots (user_id, snapshot_date DESC, computed_at DESC);

CREATE TABLE net_worth_components (
    id                  UUID           NOT NULL,
    snapshot_id         UUID           NOT NULL,
    user_id             UUID           NOT NULL,
    component_kind      VARCHAR(16)    NOT NULL,
    asset_class         VARCHAR(48)    NOT NULL,
    source_service      VARCHAR(48)    NOT NULL,
    source_provider     VARCHAR(64)    NULL,
    original_currency   CHAR(3)        NOT NULL,
    original_amount     NUMERIC(19, 4) NOT NULL,
    reporting_currency  CHAR(3)        NOT NULL,
    converted_amount    NUMERIC(19, 4) NULL,
    fx_rate_snapshot_id UUID           NULL,
    is_stale            BOOLEAN        NOT NULL DEFAULT FALSE,
    valuation_at        TIMESTAMPTZ    NULL,
    retrieved_at        TIMESTAMPTZ    NOT NULL,
    CONSTRAINT pk_net_worth_components PRIMARY KEY (id),
    CONSTRAINT fk_nw_components_snapshot FOREIGN KEY (snapshot_id)
        REFERENCES net_worth_snapshots (id) ON DELETE CASCADE,
    CONSTRAINT fk_nw_components_fx FOREIGN KEY (fx_rate_snapshot_id)
        REFERENCES fx_rate_snapshots (id),
    CONSTRAINT ck_nw_components_kind CHECK (component_kind IN ('ASSET', 'LIABILITY')),
    CONSTRAINT ck_nw_components_orig_curr CHECK (original_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_nw_components_rep_curr CHECK (reporting_currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_nw_components_fx_provenance CHECK (
        original_currency = reporting_currency
            OR converted_amount IS NULL
            OR fx_rate_snapshot_id IS NOT NULL
    )
);

CREATE INDEX idx_nw_components_snapshot
    ON net_worth_components (snapshot_id, component_kind);

CREATE TABLE calculation_runs (
    id                  UUID        NOT NULL,
    user_id             UUID        NOT NULL,
    calculation_type    VARCHAR(48) NOT NULL,
    formula_version     VARCHAR(32) NOT NULL,
    correlation_id      UUID        NOT NULL,
    period_start        DATE        NULL,
    period_end          DATE        NULL,
    currency            CHAR(3)     NOT NULL,
    fx_rate_snapshot_id UUID        NULL,
    input_summary       JSONB       NOT NULL,
    output_values       JSONB       NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_calculation_runs PRIMARY KEY (id),
    CONSTRAINT fk_calc_runs_fx FOREIGN KEY (fx_rate_snapshot_id)
        REFERENCES fx_rate_snapshots (id),
    CONSTRAINT ck_calc_runs_currency_iso CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE INDEX idx_calc_runs_user_created
    ON calculation_runs (user_id, created_at DESC);
