package com.shopsphere.inventory.dto.response;

import com.shopsphere.inventory.enums.MovementType;

import java.time.LocalDateTime;

/** One entry in a product's stock history. */
public record StockMovementResponse(
        Long id,
        String productId,
        MovementType type,
        int quantity,
        int quantityOnHandAfter,
        int quantityReservedAfter,
        String reason,
        String referenceId,
        String performedBy,
        LocalDateTime createdAt
) {
}
