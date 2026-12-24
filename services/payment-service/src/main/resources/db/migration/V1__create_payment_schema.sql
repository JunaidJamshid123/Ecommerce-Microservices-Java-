-- payment-service schema, version 1 (PostgreSQL).
-- Managed by Flyway: never edit a migration that has run; add V2__..., V3__... instead.

-- One row per payment attempt. Card data is never stored: only brand and last four digits.
CREATE TABLE payments (
    id                 UUID           PRIMARY KEY,
    order_id           UUID           NOT NULL,
    order_number       VARCHAR(32)    NOT NULL,
    user_id            VARCHAR(64)    NOT NULL,
    idempotency_key    VARCHAR(100)   NOT NULL,
    amount             NUMERIC(12, 2) NOT NULL,
    currency           VARCHAR(3)     NOT NULL,
    status             VARCHAR(20)    NOT NULL,
    card_brand         VARCHAR(20)    NOT NULL,
    card_last4         VARCHAR(4)     NOT NULL,
    provider_reference VARCHAR(64)    NULL,
    failure_reason     VARCHAR(255)   NULL,
    order_confirmed    BOOLEAN        NOT NULL DEFAULT FALSE,
    refund_reference   VARCHAR(64)    NULL,
    refund_reason      VARCHAR(255)   NULL,
    refunded_by        VARCHAR(64)    NULL,
    refunded_at        TIMESTAMPTZ    NULL,
    version            BIGINT         NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ    NOT NULL,
    updated_at         TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uk_payments_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT chk_payments_status CHECK (status IN ('PROCESSING', 'SUCCEEDED', 'FAILED', 'REFUNDED')),
    CONSTRAINT chk_payments_amount CHECK (amount > 0)
);

-- At most one live payment per order: failed attempts may be retried, but an order is never charged twice.
CREATE UNIQUE INDEX uk_payments_order_live ON payments (order_id) WHERE status IN ('PROCESSING', 'SUCCEEDED', 'REFUNDED');
CREATE INDEX idx_payments_order ON payments (order_id);
CREATE INDEX idx_payments_user_created ON payments (user_id, created_at DESC);
CREATE INDEX idx_payments_status_created ON payments (status, created_at DESC);
-- Work queue of the reconciliation job.
CREATE INDEX idx_payments_unconfirmed ON payments (updated_at) WHERE status = 'SUCCEEDED' AND order_confirmed = FALSE;
