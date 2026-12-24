package com.shopsphere.product.dto.response;

/** Short category info embedded in product responses. */
public record CategorySummary(String id, String name, String slug) {
}
