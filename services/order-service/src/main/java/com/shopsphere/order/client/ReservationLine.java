package com.shopsphere.order.client;

/** One product and quantity to reserve in inventory-service. */
public record ReservationLine(String productId, int quantity) {
}
