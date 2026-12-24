package com.shopsphere.product.mapper;

import com.shopsphere.product.dto.request.CategoryRequest;
import com.shopsphere.product.dto.response.CategoryResponse;
import com.shopsphere.product.dto.response.CategorySummary;
import com.shopsphere.product.entity.Category;
import org.springframework.stereotype.Component;

import java.util.List;

/** Converts category documents to response DTOs, including building the tree. */
@Component
public class CategoryMapper {

    public CategoryResponse toResponse(Category category) {
        return toResponse(category, List.of());
    }

    public CategoryResponse toResponse(Category category, List<CategoryResponse> children) {
        return new CategoryResponse(
                category.getId(),
                category.getName(),
                category.getSlug(),
                category.getDescription(),
                category.getParentId(),
                category.isActive(),
                category.getCreatedAt(),
                category.getUpdatedAt(),
                children);
    }

    public CategorySummary toSummary(Category category) {
        return new CategorySummary(category.getId(), category.getName(), category.getSlug());
    }

    public void updateEntity(Category category, CategoryRequest request) {
        category.setName(request.name().trim());
        category.setDescription(blankToNull(request.description()));
        if (request.active() != null) {
            category.setActive(request.active());
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
