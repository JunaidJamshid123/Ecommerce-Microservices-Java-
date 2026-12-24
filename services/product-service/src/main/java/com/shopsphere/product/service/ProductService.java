package com.shopsphere.product.service;

import com.shopsphere.product.dto.request.ProductQueryParams;
import com.shopsphere.product.dto.request.ProductRequest;
import com.shopsphere.product.dto.request.ProductSearchCriteria;
import com.shopsphere.product.dto.response.CategorySummary;
import com.shopsphere.product.dto.response.PageResponse;
import com.shopsphere.product.dto.response.ProductResponse;
import com.shopsphere.product.entity.Category;
import com.shopsphere.product.entity.Product;
import com.shopsphere.product.enums.ProductSort;
import com.shopsphere.product.enums.ProductStatus;
import com.shopsphere.product.exception.BadRequestException;
import com.shopsphere.product.exception.ConflictException;
import com.shopsphere.product.exception.ResourceNotFoundException;
import com.shopsphere.product.mapper.CategoryMapper;
import com.shopsphere.product.mapper.ProductMapper;
import com.shopsphere.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Business logic for products: search, create, update, status changes and deletion. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final CategoryService categoryService;
    private final ProductMapper productMapper;
    private final CategoryMapper categoryMapper;

    public PageResponse<ProductResponse> searchCatalog(ProductQueryParams params, ProductSort sort, int page, int size) {
        Collection<String> categoryIds = null;
        if (hasText(params.categoryId())) {
            categoryIds = categoryService.getVisibleSubtreeIds(params.categoryId().trim());
            if (categoryIds.isEmpty()) {
                return emptyPage(page, size);
            }
        }
        return search(params, categoryIds, ProductStatus.ACTIVE, sort, page, size);
    }

    public ProductResponse getCatalogProduct(String id) {
        return toResponse(productRepository.findByIdAndStatus(id, ProductStatus.ACTIVE)
                .orElseThrow(() -> ResourceNotFoundException.of("Product", id)));
    }

    public ProductResponse getCatalogProductBySlug(String slug) {
        return toResponse(productRepository.findBySlugAndStatus(slug, ProductStatus.ACTIVE)
                .orElseThrow(() -> ResourceNotFoundException.of("Product", slug)));
    }

    public PageResponse<ProductResponse> searchAll(ProductQueryParams params, ProductStatus status,
                                                   ProductSort sort, int page, int size) {
        Collection<String> categoryIds = null;
        if (hasText(params.categoryId())) {
            categoryIds = categoryService.getSubtreeIds(params.categoryId().trim());
            if (categoryIds.isEmpty()) {
                return emptyPage(page, size);
            }
        }
        return search(params, categoryIds, status, sort, page, size);
    }

    public ProductResponse getProduct(String id) {
        return toResponse(findProduct(id));
    }

    public ProductResponse createProduct(ProductRequest request) {
        String sku = ProductMapper.normalizeSku(request.sku());
        if (productRepository.existsBySku(sku)) {
            throw new ConflictException("A product with SKU " + sku + " already exists.");
        }
        requireCategory(request.categoryId());

        Product product = new Product();
        productMapper.updateEntity(product, request);
        product.setSlug(SlugGenerator.uniqueSlug(product.getName(), productRepository::existsBySlug));
        product.setStatus(request.status() == null ? ProductStatus.DRAFT : request.status());

        Product saved = productRepository.save(product);
        log.info("Created product {} (sku {})", saved.getId(), saved.getSku());
        return toResponse(saved);
    }

    public ProductResponse updateProduct(String id, ProductRequest request) {
        Product product = findProduct(id);
        String sku = ProductMapper.normalizeSku(request.sku());
        if (!sku.equals(product.getSku()) && productRepository.existsBySku(sku)) {
            throw new ConflictException("A product with SKU " + sku + " already exists.");
        }
        requireCategory(request.categoryId());

        productMapper.updateEntity(product, request);
        if (request.status() != null) {
            product.setStatus(request.status());
        }
        return toResponse(productRepository.save(product));
    }

    public ProductResponse updateStatus(String id, ProductStatus status) {
        Product product = findProduct(id);
        product.setStatus(status);
        log.info("Product {} status -> {}", id, status);
        return toResponse(productRepository.save(product));
    }

    public void deleteProduct(String id) {
        Product product = findProduct(id);
        productRepository.delete(product);
        log.info("Deleted product {} (sku {})", id, product.getSku());
    }

    private PageResponse<ProductResponse> search(ProductQueryParams params, Collection<String> categoryIds,
                                                 ProductStatus status, ProductSort sort, int page, int size) {
        if (params.minPrice() != null && params.maxPrice() != null
                && params.minPrice().compareTo(params.maxPrice()) > 0) {
            throw new BadRequestException("minPrice must not be greater than maxPrice.");
        }
        ProductSearchCriteria criteria = new ProductSearchCriteria(params.q(), categoryIds, params.brand(),
                params.minPrice(), params.maxPrice(), params.tag(), status);
        Page<Product> result = productRepository.search(criteria, PageRequest.of(page, size, sort.toSort()));
        return PageResponse.from(toResponsePage(result));
    }

    private Page<ProductResponse> toResponsePage(Page<Product> products) {
        Set<String> categoryIds = products.stream().map(Product::getCategoryId).collect(Collectors.toSet());
        Map<String, Category> categories = categoryService.findByIds(categoryIds);
        return products.map(p -> productMapper.toResponse(p, summary(categories.get(p.getCategoryId()))));
    }

    private ProductResponse toResponse(Product product) {
        Map<String, Category> categories = categoryService.findByIds(List.of(product.getCategoryId()));
        return productMapper.toResponse(product, summary(categories.get(product.getCategoryId())));
    }

    private CategorySummary summary(Category category) {
        return category == null ? null : categoryMapper.toSummary(category);
    }

    private Product findProduct(String id) {
        return productRepository.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Product", id));
    }

    private void requireCategory(String categoryId) {
        if (!categoryService.exists(categoryId.trim())) {
            throw new BadRequestException("Category not found: " + categoryId);
        }
    }

    private static PageResponse<ProductResponse> emptyPage(int page, int size) {
        return new PageResponse<>(List.of(), page, size, 0, 0);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
