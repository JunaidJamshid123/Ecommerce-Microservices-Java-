package com.shopsphere.order.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

/** The product fields order-service reads from product-service's public catalog. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProductSnapshot(String id, String sku, String name, BigDecimal price, String currency, String status) {
}
