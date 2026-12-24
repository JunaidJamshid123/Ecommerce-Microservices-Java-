package com.shopsphere.inventory.dto.response;

import java.time.LocalDateTime;

/** Admin view of an inventory record: on-hand, reserved and available units. */
public record InventoryResponse(
        String productId,
        String sku,
        int quantityOnHand,
        int quantityReserved,
        int quantityAvailable,
        int lowStockThreshold,
        boolean lowStock,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
