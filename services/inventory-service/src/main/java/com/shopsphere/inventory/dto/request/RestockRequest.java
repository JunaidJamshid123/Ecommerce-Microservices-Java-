package com.shopsphere.inventory.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request body for adding received units to stock. */
public record RestockRequest(

        @NotNull @Min(1) @Max(1_000_000)
        Integer quantity,

        @Size(max = 255)
        String reason
) {
}
