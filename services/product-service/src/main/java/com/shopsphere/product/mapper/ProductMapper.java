package com.shopsphere.product.mapper;

import com.shopsphere.product.dto.request.ProductRequest;
import com.shopsphere.product.dto.response.CategorySummary;
import com.shopsphere.product.dto.response.ProductResponse;
import com.shopsphere.product.entity.Product;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Converts between product documents and DTOs, normalising SKU and tags. */
@Component
public class ProductMapper {

    public static final String DEFAULT_CURRENCY = "USD";

    public ProductResponse toResponse(Product product, CategorySummary category) {
        return new ProductResponse(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getSlug(),
                product.getDescription(),
                product.getBrand(),
                category,
                product.getPrice(),
                product.getCurrency(),
                List.copyOf(product.getImages()),
                Collections.unmodifiableMap(new LinkedHashMap<>(product.getAttributes())),
                List.copyOf(product.getTags()),
                product.getStatus(),
                product.getCreatedAt(),
                product.getUpdatedAt());
    }

    public void updateEntity(Product product, ProductRequest request) {
        product.setSku(normalizeSku(request.sku()));
        product.setName(request.name().trim());
        product.setDescription(blankToNull(request.description()));
        product.setBrand(blankToNull(request.brand()));
        product.setCategoryId(request.categoryId().trim());
        product.setPrice(request.price());
        product.setCurrency(request.currency() == null ? DEFAULT_CURRENCY : request.currency());
        product.setImages(request.images() == null ? new ArrayList<>()
                : new ArrayList<>(request.images().stream().map(String::trim).toList()));
        product.setAttributes(normalizeAttributes(request.attributes()));
        product.setTags(normalizeTags(request.tags()));
    }

    public static String normalizeSku(String sku) {
        return sku.trim().toUpperCase(Locale.ROOT);
    }

    private static Map<String, String> normalizeAttributes(Map<String, String> attributes) {
        Map<String, String> normalized = new LinkedHashMap<>();
        if (attributes != null) {
            attributes.forEach((key, value) -> normalized.put(key.trim(), value.trim()));
        }
        return normalized;
    }

    private static List<String> normalizeTags(List<String> tags) {
        if (tags == null) {
            return new ArrayList<>();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        tags.forEach(tag -> unique.add(tag.trim().toLowerCase(Locale.ROOT)));
        return new ArrayList<>(unique);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
