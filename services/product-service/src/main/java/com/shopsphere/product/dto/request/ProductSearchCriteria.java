package com.shopsphere.product.dto.request;

import com.shopsphere.product.enums.ProductStatus;

import java.math.BigDecimal;
import java.util.Collection;

/** Validated search filters passed to the repository, with the category expanded to its subtree. */
public record ProductSearchCriteria(
        String query,
        Collection<String> categoryIds,
        String brand,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        String tag,
        ProductStatus status
) {
}
