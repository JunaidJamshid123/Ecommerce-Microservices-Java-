package com.shopsphere.inventory.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Request body for changing a product's low-stock threshold. */
public record UpdateThresholdRequest(

        @NotNull @Min(0) @Max(1_000_000)
        Integer lowStockThreshold
) {
}
