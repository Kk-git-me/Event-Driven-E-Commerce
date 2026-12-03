-- ==============================================================================
-- Flyway Migration V1: Order Service Schema
-- Tables: orders, order_items, seller_fulfillments, fulfillment_items,
--         order_sagas, order_status_history, outbox_events, processed_events
-- ==============================================================================

CREATE TABLE IF NOT EXISTS orders (
    id              UUID PRIMARY KEY,
    buyer_id        UUID NOT NULL,
    total_amount    NUMERIC(12, 2) NOT NULL,
    status          VARCHAR(30) NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_orders_idempotency UNIQUE (buyer_id, idempotency_key),
    CONSTRAINT chk_orders_total CHECK (total_amount >= 0)
);

CREATE INDEX IF NOT EXISTS idx_orders_buyer ON orders (buyer_id);
CREATE INDEX IF NOT EXISTS idx_orders_status ON orders (status);

CREATE TABLE IF NOT EXISTS order_items (
    id              UUID PRIMARY KEY,
    order_id        UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    seller_id       UUID NOT NULL,
    product_id      UUID NOT NULL,
    product_name    VARCHAR(200) NOT NULL,
    unit_price      NUMERIC(12, 2) NOT NULL,
    quantity        INT NOT NULL CHECK (quantity > 0),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_order_items_order ON order_items (order_id);
CREATE INDEX IF NOT EXISTS idx_order_items_seller ON order_items (seller_id);

CREATE TABLE IF NOT EXISTS seller_fulfillments (
    id               UUID PRIMARY KEY,
    order_id         UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    seller_id        UUID NOT NULL,
    status           VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    rejection_reason TEXT,
    rejected_at      TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_fulfillments_seller ON seller_fulfillments (seller_id);
CREATE INDEX IF NOT EXISTS idx_fulfillments_order ON seller_fulfillments (order_id);

CREATE TABLE IF NOT EXISTS fulfillment_items (
    id              UUID PRIMARY KEY,
    fulfillment_id  UUID NOT NULL REFERENCES seller_fulfillments(id) ON DELETE CASCADE,
    order_item_id   UUID NOT NULL REFERENCES order_items(id) ON DELETE CASCADE,
    quantity        INT NOT NULL CHECK (quantity > 0)
);

CREATE TABLE IF NOT EXISTS order_sagas (
    id              UUID PRIMARY KEY,
    order_id        UUID NOT NULL UNIQUE REFERENCES orders(id) ON DELETE CASCADE,
    current_state   VARCHAR(50) NOT NULL,
    payload         JSONB,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS order_status_history (
    id          UUID PRIMARY KEY,
    order_id    UUID NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    from_status VARCHAR(30),
    to_status   VARCHAR(30) NOT NULL,
    reason      TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_order_history_order ON order_status_history (order_id);

-- Canonical Outbox Events Table
CREATE TABLE IF NOT EXISTS outbox_events (
    id              UUID PRIMARY KEY,
    aggregatetype   VARCHAR(255) NOT NULL,
    aggregateid     VARCHAR(255) NOT NULL,
    type            VARCHAR(255) NOT NULL,
    payload         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE outbox_events REPLICA IDENTITY FULL;

-- Consumer Deduplication Table
CREATE TABLE IF NOT EXISTS processed_events (
    id              UUID PRIMARY KEY,
    event_id        VARCHAR(255) NOT NULL UNIQUE,
    processed_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
