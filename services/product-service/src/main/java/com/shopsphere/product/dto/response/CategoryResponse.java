package com.shopsphere.product.dto.response;

import java.time.Instant;
import java.util.List;

/** Category returned by the API, with its nested children. */
public record CategoryResponse(
        String id,
        String name,
        String slug,
        String description,
        String parentId,
        boolean active,
        Instant createdAt,
        Instant updatedAt,
        List<CategoryResponse> children
) {
}
