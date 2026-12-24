package com.shopsphere.inventory.dto.response;

import com.shopsphere.inventory.enums.ReservationStatus;

import java.time.LocalDateTime;
import java.util.List;

/** A reservation with its status, expiry time and lines. */
public record ReservationResponse(
        String orderId,
        ReservationStatus status,
        String reservedBy,
        LocalDateTime expiresAt,
        List<Item> items,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public record Item(String productId, int quantity) {
    }
}
