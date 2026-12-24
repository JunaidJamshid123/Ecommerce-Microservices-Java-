-- Transactional outbox: domain events are written here in the same transaction as the change, then sent to RabbitMQ.

CREATE TABLE outbox_events (
    id           UUID         PRIMARY KEY,
    event_type   VARCHAR(64)  NOT NULL,
    routing_key  VARCHAR(64)  NOT NULL,
    aggregate_id VARCHAR(64)  NOT NULL,
    payload      TEXT         NOT NULL,
    traceparent  VARCHAR(64)  NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    published_at TIMESTAMPTZ  NULL,
    attempts     INT          NOT NULL DEFAULT 0,
    last_error   VARCHAR(500) NULL
);
-- The publisher's work queue: only unpublished rows.
CREATE INDEX idx_outbox_events_pending ON outbox_events (created_at) WHERE published_at IS NULL;
CREATE INDEX idx_outbox_events_aggregate ON outbox_events (aggregate_id, created_at);

-- Customer email copied from the order, so payment events (and emails) don't need another lookup.
ALTER TABLE payments ADD COLUMN user_email VARCHAR(255) NULL;
