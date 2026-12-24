-- notification-service schema, version 1 (PostgreSQL).
-- Managed by Flyway: never edit a migration that has run; add V2__..., V3__... instead.

-- One row per consumed event; event_id is unique, so a redelivered event is never emailed twice.
CREATE TABLE notifications (
    id          UUID         PRIMARY KEY,
    event_id    UUID         NOT NULL,
    event_type  VARCHAR(64)  NOT NULL,
    source      VARCHAR(64)  NULL,
    user_id     VARCHAR(64)  NULL,
    channel     VARCHAR(20)  NOT NULL,
    recipient   VARCHAR(255) NULL,
    subject     VARCHAR(255) NULL,
    body        TEXT         NULL,
    status      VARCHAR(20)  NOT NULL,
    error       VARCHAR(500) NULL,
    attempts    INT          NOT NULL DEFAULT 0,
    occurred_at TIMESTAMPTZ  NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    sent_at     TIMESTAMPTZ  NULL,
    CONSTRAINT uk_notifications_event UNIQUE (event_id),
    CONSTRAINT chk_notifications_status CHECK (status IN ('SENT', 'SKIPPED', 'FAILED')),
    CONSTRAINT chk_notifications_channel CHECK (channel IN ('EMAIL'))
);
CREATE INDEX idx_notifications_user_created ON notifications (user_id, created_at DESC);
CREATE INDEX idx_notifications_status_created ON notifications (status, created_at DESC);
CREATE INDEX idx_notifications_type_created ON notifications (event_type, created_at DESC);
