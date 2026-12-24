package com.shopsphere.product.controller;

import com.shopsphere.product.dto.response.CategoryResponse;
import com.shopsphere.product.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Public endpoints for browsing the active category tree. */
@Tag(name = "Categories", description = "Public category tree: only active categories")
@SecurityRequirements
@RestController
@RequestMapping("/api/categories")
@RequiredArgsConstructor
public class CategoryController {

    private final CategoryService categoryService;

    @Operation(summary = "Get the category tree", description = "Top-level categories with nested children.")
    @GetMapping
    public List<CategoryResponse> getCategoryTree() {
        return categoryService.getActiveTree();
    }

    @Operation(summary = "Get a category by id", description = "The category with its active subtree.")
    @GetMapping("/{categoryId}")
    public CategoryResponse getCategory(@PathVariable String categoryId) {
        return categoryService.getActiveCategory(categoryId);
    }

    @Operation(summary = "Get a category by slug")
    @GetMapping("/slug/{slug}")
    public CategoryResponse getCategoryBySlug(@PathVariable String slug) {
        return categoryService.getActiveCategoryBySlug(slug);
    }
}
