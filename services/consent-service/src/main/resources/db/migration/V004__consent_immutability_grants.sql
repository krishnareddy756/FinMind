-- FinMind M3 Append-Only Audit & Consent History Immutability Controls (DMD-006 / M3 Gate 3)
-- Enforces BOTH least-privilege PostgreSQL role REVOKE (consent_app) AND DB-level trigger protection.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'consent_app')
       AND current_user <> 'consent_app' THEN
        REVOKE UPDATE, DELETE ON TABLE audit_events, consent_history FROM consent_app;
        GRANT SELECT, INSERT ON TABLE audit_events, consent_history TO consent_app;
    END IF;
END $$;

CREATE OR REPLACE FUNCTION prevent_immutable_log_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Table % is strictly append-only (DMD-006 / ADR-008): % is forbidden', TG_TABLE_NAME, TG_OP
        USING ERRCODE = '42501';
END;
$$;

CREATE TRIGGER trg_audit_events_append_only
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW
    EXECUTE FUNCTION prevent_immutable_log_mutation();

CREATE TRIGGER trg_consent_history_append_only
    BEFORE UPDATE OR DELETE ON consent_history
    FOR EACH ROW
    EXECUTE FUNCTION prevent_immutable_log_mutation();
