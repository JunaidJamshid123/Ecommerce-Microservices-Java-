package com.shopsphere.inventory.dto.response;

/** Public stock view of a product: available units and whether it's in stock. */
public record AvailabilityResponse(
        String productId,
        int quantityAvailable,
        boolean inStock
) {

    public static AvailabilityResponse of(String productId, int available) {
        return new AvailabilityResponse(productId, Math.max(available, 0), available > 0);
    }
}
