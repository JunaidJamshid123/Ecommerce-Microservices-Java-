package com.shopsphere.order.enums;

/** Order lifecycle: PENDING → CONFIRMED → SHIPPED → DELIVERED; PENDING → CANCELLED / EXPIRED; CONFIRMED → REFUNDED. */
public enum OrderStatus {
    PENDING, CONFIRMED, SHIPPED, DELIVERED, CANCELLED, EXPIRED, REFUNDED;

    /** Transitions an admin may request; EXPIRED is set by the expiry job and REFUNDED by payment-service. */
    public boolean canMoveTo(OrderStatus target) {
        return switch (this) {
            case PENDING -> target == CONFIRMED || target == CANCELLED;
            case CONFIRMED -> target == SHIPPED;
            case SHIPPED -> target == DELIVERED;
            case DELIVERED, CANCELLED, EXPIRED, REFUNDED -> false;
        };
    }
}
