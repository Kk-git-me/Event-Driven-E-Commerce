-- ==============================================================================
-- PostgreSQL Initialization: CDC Publications & Permissions for Service Databases
-- Runs after 02-create-service-databases.sql on fresh PostgreSQL initialization.
-- ==============================================================================

\connect identity_db
GRANT CONNECT ON DATABASE identity_db TO cdc_user;
GRANT USAGE ON SCHEMA public TO cdc_user;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO cdc_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO cdc_user;
DO $$
BEGIN
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'analytics_publication') THEN
      CREATE PUBLICATION analytics_publication FOR ALL TABLES;
   END IF;
END $$;

\connect product_db
GRANT CONNECT ON DATABASE product_db TO cdc_user;
GRANT USAGE ON SCHEMA public TO cdc_user;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO cdc_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO cdc_user;
DO $$
BEGIN
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'analytics_publication') THEN
      CREATE PUBLICATION analytics_publication FOR ALL TABLES;
   END IF;
END $$;

\connect order_db
CREATE TABLE IF NOT EXISTS outbox_events (
    id              UUID PRIMARY KEY,
    aggregatetype   VARCHAR(255) NOT NULL,
    aggregateid     VARCHAR(255) NOT NULL,
    type            VARCHAR(255) NOT NULL,
    payload         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
ALTER TABLE outbox_events REPLICA IDENTITY FULL;
GRANT CONNECT ON DATABASE order_db TO cdc_user;
GRANT USAGE ON SCHEMA public TO cdc_user;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO cdc_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO cdc_user;
DO $$
BEGIN
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'dbz_publication') THEN
      CREATE PUBLICATION dbz_publication FOR TABLE outbox_events;
   END IF;
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'analytics_publication') THEN
      CREATE PUBLICATION analytics_publication FOR ALL TABLES;
   END IF;
END $$;

\connect inventory_db
CREATE TABLE IF NOT EXISTS outbox_events (
    id              UUID PRIMARY KEY,
    aggregatetype   VARCHAR(255) NOT NULL,
    aggregateid     VARCHAR(255) NOT NULL,
    type            VARCHAR(255) NOT NULL,
    payload         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
ALTER TABLE outbox_events REPLICA IDENTITY FULL;
GRANT CONNECT ON DATABASE inventory_db TO cdc_user;
GRANT USAGE ON SCHEMA public TO cdc_user;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO cdc_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO cdc_user;
DO $$
BEGIN
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'dbz_publication') THEN
      CREATE PUBLICATION dbz_publication FOR TABLE outbox_events;
   END IF;
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'analytics_publication') THEN
      CREATE PUBLICATION analytics_publication FOR ALL TABLES;
   END IF;
END $$;

\connect payment_db
CREATE TABLE IF NOT EXISTS outbox_events (
    id              UUID PRIMARY KEY,
    aggregatetype   VARCHAR(255) NOT NULL,
    aggregateid     VARCHAR(255) NOT NULL,
    type            VARCHAR(255) NOT NULL,
    payload         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
ALTER TABLE outbox_events REPLICA IDENTITY FULL;
GRANT CONNECT ON DATABASE payment_db TO cdc_user;
GRANT USAGE ON SCHEMA public TO cdc_user;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO cdc_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO cdc_user;
DO $$
BEGIN
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'dbz_publication') THEN
      CREATE PUBLICATION dbz_publication FOR TABLE outbox_events;
   END IF;
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'analytics_publication') THEN
      CREATE PUBLICATION analytics_publication FOR ALL TABLES;
   END IF;
END $$;

\connect notification_db
GRANT CONNECT ON DATABASE notification_db TO cdc_user;
GRANT USAGE ON SCHEMA public TO cdc_user;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO cdc_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO cdc_user;
DO $$
BEGIN
   IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'analytics_publication') THEN
      CREATE PUBLICATION analytics_publication FOR ALL TABLES;
   END IF;
END $$;
