package com.shopsphere.inventory.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The product fields inventory-service reads from product-service. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProductInfo(String id, String sku, String name, String status) {
}
