package com.shopsphere.product.controller;

import com.shopsphere.product.dto.request.ProductQueryParams;
import com.shopsphere.product.dto.response.PageResponse;
import com.shopsphere.product.dto.response.ProductResponse;
import com.shopsphere.product.enums.ProductSort;
import com.shopsphere.product.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public endpoints for searching and viewing ACTIVE products. */
@Tag(name = "Products", description = "Public catalog: only ACTIVE products")
@SecurityRequirements
@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;

    @Operation(summary = "Search products", description = "Text search, category (including subcategories), brand, price range and tag filters, with sorting and paging.")
    @GetMapping
    public PageResponse<ProductResponse> searchProducts(@ParameterObject @Valid @ModelAttribute ProductQueryParams params,
                                                        @RequestParam(defaultValue = "NEWEST") ProductSort sort,
                                                        @RequestParam(defaultValue = "0") @Min(0) int page,
                                                        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return productService.searchCatalog(params, sort, page, size);
    }

    @Operation(summary = "Get a product by id")
    @GetMapping("/{productId}")
    public ProductResponse getProduct(@PathVariable String productId) {
        return productService.getCatalogProduct(productId);
    }

    @Operation(summary = "Get a product by slug")
    @GetMapping("/slug/{slug}")
    public ProductResponse getProductBySlug(@PathVariable String slug) {
        return productService.getCatalogProductBySlug(slug);
    }
}
