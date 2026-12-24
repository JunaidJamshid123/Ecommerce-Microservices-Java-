package com.shopsphere.inventory.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Request body for reserving stock for an order: the order id and its product lines. */
public record ReserveStockRequest(

        @NotBlank @Size(max = 64)
        String orderId,

        @NotEmpty @Size(max = 100)
        List<@Valid @NotNull Item> items
) {

    public record Item(

            @NotBlank @Size(max = 64)
            String productId,

            @NotNull @Min(1) @Max(10_000)
            Integer quantity
    ) {
    }
}
