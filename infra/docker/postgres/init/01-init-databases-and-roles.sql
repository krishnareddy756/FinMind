-- =============================================================================
-- FinMind Local Development PostgreSQL 16 Bootstrap
-- Creates 7 isolated per-service databases (DEC-05 / ADR-005), dedicated
-- migration owner roles (*_migrator), and least-privilege runtime roles (*_app).
--
-- Cross-database isolation: PUBLIC CONNECT is revoked on every database so a
-- misconfigured service cannot query another microservice's database even in
-- local development.
--
-- NOTE: Passwords below are local Docker development placeholders ONLY and
-- match infra/docker/.env.example. Production uses AWS RDS + Secrets Manager.
-- =============================================================================

-- 1. Create migrator (DDL owner) and least-privilege runtime roles
CREATE ROLE identity_migrator  WITH LOGIN PASSWORD 'local_dev_identity_migrator_pw';
CREATE ROLE identity_app       WITH LOGIN PASSWORD 'local_dev_identity_app_pw';

CREATE ROLE consent_migrator   WITH LOGIN PASSWORD 'local_dev_consent_migrator_pw';
CREATE ROLE consent_app        WITH LOGIN PASSWORD 'local_dev_consent_app_pw';

CREATE ROLE expense_migrator   WITH LOGIN PASSWORD 'local_dev_expense_migrator_pw';
CREATE ROLE expense_app        WITH LOGIN PASSWORD 'local_dev_expense_app_pw';

CREATE ROLE analytics_migrator WITH LOGIN PASSWORD 'local_dev_analytics_migrator_pw';
CREATE ROLE analytics_app      WITH LOGIN PASSWORD 'local_dev_analytics_app_pw';

CREATE ROLE portfolio_migrator WITH LOGIN PASSWORD 'local_dev_portfolio_migrator_pw';
CREATE ROLE portfolio_app      WITH LOGIN PASSWORD 'local_dev_portfolio_app_pw';

CREATE ROLE news_migrator      WITH LOGIN PASSWORD 'local_dev_news_migrator_pw';
CREATE ROLE news_app           WITH LOGIN PASSWORD 'local_dev_news_app_pw';

CREATE ROLE ai_cfo_migrator    WITH LOGIN PASSWORD 'local_dev_ai_cfo_migrator_pw';
CREATE ROLE ai_cfo_app         WITH LOGIN PASSWORD 'local_dev_ai_cfo_app_pw';

-- 2. Create 7 isolated per-service databases owned by their migrator role
CREATE DATABASE identity_db      OWNER identity_migrator;
CREATE DATABASE consent_audit_db OWNER consent_migrator;
CREATE DATABASE expense_db       OWNER expense_migrator;
CREATE DATABASE analytics_db     OWNER analytics_migrator;
CREATE DATABASE portfolio_db     OWNER portfolio_migrator;
CREATE DATABASE news_db          OWNER news_migrator;
CREATE DATABASE ai_cfo_db        OWNER ai_cfo_migrator;

-- 3. Revoke PUBLIC access on every database and grant strictly scoped CONNECT
REVOKE ALL ON DATABASE identity_db      FROM PUBLIC;
REVOKE ALL ON DATABASE consent_audit_db FROM PUBLIC;
REVOKE ALL ON DATABASE expense_db       FROM PUBLIC;
REVOKE ALL ON DATABASE analytics_db     FROM PUBLIC;
REVOKE ALL ON DATABASE portfolio_db     FROM PUBLIC;
REVOKE ALL ON DATABASE news_db          FROM PUBLIC;
REVOKE ALL ON DATABASE ai_cfo_db        FROM PUBLIC;

GRANT CONNECT ON DATABASE identity_db      TO identity_migrator, identity_app;
GRANT CONNECT ON DATABASE consent_audit_db TO consent_migrator, consent_app;
GRANT CONNECT ON DATABASE expense_db       TO expense_migrator, expense_app;
GRANT CONNECT ON DATABASE analytics_db     TO analytics_migrator, analytics_app;
GRANT CONNECT ON DATABASE portfolio_db     TO portfolio_migrator, portfolio_app;
GRANT CONNECT ON DATABASE news_db          TO news_migrator, news_app;
GRANT CONNECT ON DATABASE ai_cfo_db        TO ai_cfo_migrator, ai_cfo_app;

-- 4. Configure schema ownership and default privileges inside each isolated DB

\connect identity_db
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO identity_migrator;
GRANT USAGE ON SCHEMA public TO identity_app;
ALTER DEFAULT PRIVILEGES FOR ROLE identity_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO identity_app;
ALTER DEFAULT PRIVILEGES FOR ROLE identity_migrator IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO identity_app;

\connect consent_audit_db
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO consent_migrator;
GRANT USAGE ON SCHEMA public TO consent_app;
-- consent_migrator runs Flyway DDL; M3 V003 explicitly revokes UPDATE/DELETE
-- on audit_events and consent_history from consent_app for append-only immutability.
ALTER DEFAULT PRIVILEGES FOR ROLE consent_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO consent_app;
ALTER DEFAULT PRIVILEGES FOR ROLE consent_migrator IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO consent_app;

\connect expense_db
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO expense_migrator;
GRANT USAGE ON SCHEMA public TO expense_app;
ALTER DEFAULT PRIVILEGES FOR ROLE expense_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO expense_app;
ALTER DEFAULT PRIVILEGES FOR ROLE expense_migrator IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO expense_app;

\connect analytics_db
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO analytics_migrator;
GRANT USAGE ON SCHEMA public TO analytics_app;
ALTER DEFAULT PRIVILEGES FOR ROLE analytics_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO analytics_app;
ALTER DEFAULT PRIVILEGES FOR ROLE analytics_migrator IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO analytics_app;

\connect portfolio_db
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO portfolio_migrator;
GRANT USAGE ON SCHEMA public TO portfolio_app;
ALTER DEFAULT PRIVILEGES FOR ROLE portfolio_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO portfolio_app;
ALTER DEFAULT PRIVILEGES FOR ROLE portfolio_migrator IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO portfolio_app;

\connect news_db
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO news_migrator;
GRANT USAGE ON SCHEMA public TO news_app;
ALTER DEFAULT PRIVILEGES FOR ROLE news_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO news_app;
ALTER DEFAULT PRIVILEGES FOR ROLE news_migrator IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO news_app;

\connect ai_cfo_db
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO ai_cfo_migrator;
GRANT USAGE ON SCHEMA public TO ai_cfo_app;
ALTER DEFAULT PRIVILEGES FOR ROLE ai_cfo_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ai_cfo_app;
ALTER DEFAULT PRIVILEGES FOR ROLE ai_cfo_migrator IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO ai_cfo_app;
