package com.shopsphere.product.controller;

import com.shopsphere.product.dto.request.ProductQueryParams;
import com.shopsphere.product.dto.request.ProductRequest;
import com.shopsphere.product.dto.request.ProductStatusRequest;
import com.shopsphere.product.dto.response.PageResponse;
import com.shopsphere.product.dto.response.ProductResponse;
import com.shopsphere.product.enums.ProductSort;
import com.shopsphere.product.enums.ProductStatus;
import com.shopsphere.product.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin endpoints under /api/admin/products: create, update, change status, search and delete. */
@Tag(name = "Product management", description = "ADMIN or MANAGER; delete is ADMIN only")
@RestController
@RequestMapping("/api/admin/products")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
public class AdminProductController {

    private final ProductService productService;

    @Operation(summary = "Search all products", description = "Same filters as the public search, plus status; includes DRAFT and ARCHIVED products.")
    @GetMapping
    public PageResponse<ProductResponse> searchProducts(@ParameterObject @Valid @ModelAttribute ProductQueryParams params,
                                                        @RequestParam(required = false) ProductStatus status,
                                                        @RequestParam(defaultValue = "NEWEST") ProductSort sort,
                                                        @RequestParam(defaultValue = "0") @Min(0) int page,
                                                        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return productService.searchAll(params, status, sort, page, size);
    }

    @Operation(summary = "Get any product by id")
    @GetMapping("/{productId}")
    public ProductResponse getProduct(@PathVariable String productId) {
        return productService.getProduct(productId);
    }

    @Operation(summary = "Create a product", description = "The slug is generated from the name. SKU must be unique.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductResponse createProduct(@Valid @RequestBody ProductRequest request) {
        return productService.createProduct(request);
    }

    @Operation(summary = "Replace a product", description = "Replaces every editable field.")
    @PutMapping("/{productId}")
    public ProductResponse updateProduct(@PathVariable String productId, @Valid @RequestBody ProductRequest request) {
        return productService.updateProduct(productId, request);
    }
    @Operation(summary = "Change a product's status", description = "DRAFT, ACTIVE or ARCHIVED.")
    @PatchMapping("/{productId}/status")
    public ProductResponse updateStatus(@PathVariable String productId, @Valid @RequestBody ProductStatusRequest request) {
        return productService.updateStatus(productId, request.status());
    }

    @Operation(summary = "Delete a product", description = "ADMIN only. Prefer archiving.")
    @DeleteMapping("/{productId}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProduct(@PathVariable String productId) {
        productService.deleteProduct(productId);
    }
}
