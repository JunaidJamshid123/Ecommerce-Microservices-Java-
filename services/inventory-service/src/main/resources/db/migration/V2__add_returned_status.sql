-- Refunds: a CONFIRMED reservation can become RETURNED, which records a RETURNED stock movement.

ALTER TABLE stock_reservations DROP CHECK chk_stock_reservations_status;
ALTER TABLE stock_reservations ADD CONSTRAINT chk_stock_reservations_status
    CHECK (status IN ('RESERVED', 'CONFIRMED', 'RELEASED', 'EXPIRED', 'RETURNED'));

ALTER TABLE stock_movements DROP CHECK chk_stock_movements_type;
ALTER TABLE stock_movements ADD CONSTRAINT chk_stock_movements_type
    CHECK (type IN ('INITIAL', 'RESTOCK', 'ADJUSTMENT', 'RESERVED', 'RELEASED', 'SOLD', 'RETURNED'));
