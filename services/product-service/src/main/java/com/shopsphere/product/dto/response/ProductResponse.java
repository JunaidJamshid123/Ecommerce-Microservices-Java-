package com.shopsphere.product.dto.response;

import com.shopsphere.product.enums.ProductStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Product returned by the API. */
public record ProductResponse(
        String id,
        String sku,
        String name,
        String slug,
        String description,
        String brand,
        CategorySummary category,
        BigDecimal price,
        String currency,
        List<String> images,
        Map<String, String> attributes,
        List<String> tags,
        ProductStatus status,
        Instant createdAt,
        Instant updatedAt
) {
}
