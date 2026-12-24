package com.shopsphere.inventory.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body for creating a product's inventory record. */
public record CreateInventoryRequest(

        @NotBlank @Size(max = 64)
        String productId,

        @NotNull @Min(0) @Max(1_000_000)
        Integer initialQuantity,

        @Min(0) @Max(1_000_000)
        Integer lowStockThreshold
) {
}
