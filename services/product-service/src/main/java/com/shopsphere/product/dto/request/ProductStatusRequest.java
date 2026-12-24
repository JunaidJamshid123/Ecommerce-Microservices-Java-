package com.shopsphere.product.dto.request;

import com.shopsphere.product.enums.ProductStatus;
import jakarta.validation.constraints.NotNull;

/** Request body for changing a product's status. */
public record ProductStatusRequest(

        @NotNull
        ProductStatus status
) {
}
