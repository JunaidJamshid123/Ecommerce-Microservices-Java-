package com.shopsphere.product.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Search filters accepted from the query string (text, category, brand, price range, tag). */
public record ProductQueryParams(

        @Size(max = 100)
        String q,

        String categoryId,

        @Size(max = 100)
        String brand,

        @DecimalMin("0")
        BigDecimal minPrice,

        @DecimalMin("0")
        BigDecimal maxPrice,

        @Size(max = 50)
        String tag
) {
}
