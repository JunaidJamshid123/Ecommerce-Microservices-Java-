-- inventory-service schema, version 1.
-- Managed by Flyway: never edit a migration that has run; add V2__..., V3__... instead.

-- Stock level per product. available = quantity_on_hand - quantity_reserved.
CREATE TABLE inventory_items (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    product_id          VARCHAR(64)  NOT NULL,
    sku                 VARCHAR(64)  NOT NULL,
    quantity_on_hand    INT          NOT NULL,
    quantity_reserved   INT          NOT NULL DEFAULT 0,
    low_stock_threshold INT          NOT NULL DEFAULT 5,
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          DATETIME(6)  NOT NULL,
    updated_at          DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_inventory_items_product UNIQUE (product_id),
    CONSTRAINT chk_inventory_on_hand_non_negative CHECK (quantity_on_hand >= 0),
    CONSTRAINT chk_inventory_reserved_range CHECK (quantity_reserved >= 0 AND quantity_reserved <= quantity_on_hand),
    CONSTRAINT chk_inventory_threshold_non_negative CHECK (low_stock_threshold >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- One reservation per order; holds stock until the order is confirmed or released.
CREATE TABLE stock_reservations (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    order_id    VARCHAR(64)  NOT NULL,
    status      VARCHAR(20)  NOT NULL,
    reserved_by VARCHAR(64)  NULL,
    expires_at  DATETIME(6)  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    created_at  DATETIME(6)  NOT NULL,
    updated_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_stock_reservations_order UNIQUE (order_id),
    CONSTRAINT chk_stock_reservations_status CHECK (status IN ('RESERVED', 'CONFIRMED', 'RELEASED', 'EXPIRED')),
    INDEX idx_stock_reservations_status_expires (status, expires_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Products and quantities held by a reservation.
CREATE TABLE stock_reservation_items (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    reservation_id BIGINT      NOT NULL,
    product_id     VARCHAR(64) NOT NULL,
    quantity       INT         NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_reservation_items_reservation FOREIGN KEY (reservation_id)
        REFERENCES stock_reservations (id) ON DELETE CASCADE,
    CONSTRAINT uk_reservation_items_product UNIQUE (reservation_id, product_id),
    CONSTRAINT chk_reservation_items_quantity_positive CHECK (quantity > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Append-only audit log of every stock change.
CREATE TABLE stock_movements (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,
    product_id              VARCHAR(64)  NOT NULL,
    type                    VARCHAR(20)  NOT NULL,
    quantity                INT          NOT NULL,
    quantity_on_hand_after  INT          NOT NULL,
    quantity_reserved_after INT          NOT NULL,
    reason                  VARCHAR(255) NULL,
    reference_id            VARCHAR(64)  NULL,
    performed_by            VARCHAR(64)  NULL,
    created_at              DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_stock_movements_type CHECK (type IN ('INITIAL', 'RESTOCK', 'ADJUSTMENT', 'RESERVED', 'RELEASED', 'SOLD')),
    INDEX idx_stock_movements_product_created (product_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
