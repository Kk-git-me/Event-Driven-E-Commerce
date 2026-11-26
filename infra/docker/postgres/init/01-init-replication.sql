-- ==============================================================================
-- PostgreSQL Initialization: CDC User, Permissions & Outbox Table
-- ==============================================================================

-- 1. Create dedicated CDC user with REPLICATION privilege
DO
$do$
BEGIN
   IF NOT EXISTS (
      SELECT FROM pg_catalog.pg_roles
      WHERE  rolname = 'cdc_user') THEN
      CREATE ROLE cdc_user WITH REPLICATION LOGIN PASSWORD 'cdc_password';
   END IF;
END
$do$;

-- 2. Grant connection and read permissions
GRANT CONNECT ON DATABASE ecommerce TO cdc_user;
GRANT USAGE ON SCHEMA public TO cdc_user;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO cdc_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO cdc_user;

-- 3. Create canonical outbox_events table contract
CREATE TABLE IF NOT EXISTS outbox_events (
    id              UUID PRIMARY KEY,
    aggregatetype   VARCHAR(255) NOT NULL,
    aggregateid     VARCHAR(255) NOT NULL,
    type            VARCHAR(255) NOT NULL,
    payload         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Set REPLICA IDENTITY FULL to ensure full previous/current state decoding if needed
ALTER TABLE outbox_events REPLICA IDENTITY FULL;

-- 4. Create publication for Debezium CDC and assign ownership to cdc_user
ALTER TABLE outbox_events OWNER TO cdc_user;
DROP PUBLICATION IF EXISTS dbz_publication;
CREATE PUBLICATION dbz_publication FOR TABLE outbox_events;
ALTER PUBLICATION dbz_publication OWNER TO cdc_user;
