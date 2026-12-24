-- order-service schema, version 1 (PostgreSQL).
-- Managed by Flyway: never edit a migration that has run; add V2__..., V3__... instead.

-- One shopping cart per user; all lines share the cart's currency.
CREATE TABLE carts (
    id         BIGSERIAL    PRIMARY KEY,
    user_id    VARCHAR(64)  NOT NULL,
    currency   VARCHAR(3)   NULL,
    version    BIGINT       NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_carts_user UNIQUE (user_id)
);

-- Cart lines with a snapshot of the product taken when the line was last set.
CREATE TABLE cart_items (
    id           BIGSERIAL      PRIMARY KEY,
    cart_id      BIGINT         NOT NULL REFERENCES carts (id) ON DELETE CASCADE,
    product_id   VARCHAR(64)    NOT NULL,
    sku          VARCHAR(64)    NOT NULL,
    product_name VARCHAR(200)   NOT NULL,
    unit_price   NUMERIC(12, 2) NOT NULL,
    quantity     INT            NOT NULL,
    created_at   TIMESTAMPTZ    NOT NULL,
    updated_at   TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uk_cart_items_product UNIQUE (cart_id, product_id),
    CONSTRAINT chk_cart_items_quantity CHECK (quantity > 0),
    CONSTRAINT chk_cart_items_price CHECK (unit_price >= 0)
);

-- Orders; the id is also the inventory reservation's orderId. Shipping address is copied at checkout.
CREATE TABLE orders (
    id                  UUID           PRIMARY KEY,
    order_number        VARCHAR(32)    NOT NULL,
    user_id             VARCHAR(64)    NOT NULL,
    user_email          VARCHAR(255)   NULL,
    status              VARCHAR(20)    NOT NULL,
    currency            VARCHAR(3)     NOT NULL,
    total_amount        NUMERIC(12, 2) NOT NULL,
    ship_address_line   VARCHAR(255)   NOT NULL,
    ship_city           VARCHAR(100)   NOT NULL,
    ship_state          VARCHAR(100)   NULL,
    ship_country        VARCHAR(100)   NOT NULL,
    ship_postal_code    VARCHAR(20)    NULL,
    expires_at          TIMESTAMPTZ    NULL,
    version             BIGINT         NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ    NOT NULL,
    updated_at          TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uk_orders_number UNIQUE (order_number),
    CONSTRAINT chk_orders_status CHECK (status IN ('PENDING', 'CONFIRMED', 'SHIPPED', 'DELIVERED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT chk_orders_total CHECK (total_amount >= 0)
);
CREATE INDEX idx_orders_user_created ON orders (user_id, created_at DESC);
CREATE INDEX idx_orders_status_created ON orders (status, created_at DESC);
CREATE INDEX idx_orders_pending_expiry ON orders (expires_at) WHERE status = 'PENDING';

-- Products, prices and quantities bought in an order (prices fixed at checkout).
CREATE TABLE order_items (
    id           BIGSERIAL      PRIMARY KEY,
    order_id     UUID           NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id   VARCHAR(64)    NOT NULL,
    sku          VARCHAR(64)    NOT NULL,
    product_name VARCHAR(200)   NOT NULL,
    unit_price   NUMERIC(12, 2) NOT NULL,
    quantity     INT            NOT NULL,
    line_total   NUMERIC(12, 2) NOT NULL,
    CONSTRAINT chk_order_items_quantity CHECK (quantity > 0)
);
CREATE INDEX idx_order_items_order ON order_items (order_id);

-- Audit trail of every status change.
CREATE TABLE order_status_history (
    id          BIGSERIAL    PRIMARY KEY,
    order_id    UUID         NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    from_status VARCHAR(20)  NULL,
    to_status   VARCHAR(20)  NOT NULL,
    changed_by  VARCHAR(64)  NOT NULL,
    note        VARCHAR(255) NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_order_status_history_order ON order_status_history (order_id, created_at);
