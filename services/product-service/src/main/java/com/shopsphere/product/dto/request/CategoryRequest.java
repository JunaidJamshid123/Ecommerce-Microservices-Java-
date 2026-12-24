package com.shopsphere.product.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request body for creating or updating a category. */
public record CategoryRequest(

        @NotBlank @Size(max = 100)
        String name,

        @Size(max = 1000)
        String description,

        String parentId,

        Boolean active
) {
}
