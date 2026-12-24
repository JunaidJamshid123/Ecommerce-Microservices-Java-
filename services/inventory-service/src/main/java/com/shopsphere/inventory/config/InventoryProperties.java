package com.shopsphere.inventory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Settings under inventory.*: reservation lifetime, default low-stock threshold, product-service URL. */
@ConfigurationProperties(prefix = "inventory")
public record InventoryProperties(
        @DefaultValue("15m") Duration reservationTtl,
        @DefaultValue("5") int defaultLowStockThreshold,
        @DefaultValue("http://product-service") String productServiceUrl
) {
}
