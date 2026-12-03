-- ==============================================================================
-- PostgreSQL Initialization: Analytics Database Schemas
-- Creates one schema per microservice database inside analytics_db.
-- ==============================================================================

\connect analytics_db

CREATE SCHEMA IF NOT EXISTS identity_db;
CREATE SCHEMA IF NOT EXISTS product_db;
CREATE SCHEMA IF NOT EXISTS order_db;
CREATE SCHEMA IF NOT EXISTS inventory_db;
CREATE SCHEMA IF NOT EXISTS payment_db;
CREATE SCHEMA IF NOT EXISTS notification_db;
