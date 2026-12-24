package com.shopsphere.inventory.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body for a manual stock correction: a non-zero delta and a reason. */
public record AdjustStockRequest(

        @NotNull @Min(-1_000_000) @Max(1_000_000)
        Integer delta,

        @NotBlank @Size(max = 255)
        String reason
) {
}
