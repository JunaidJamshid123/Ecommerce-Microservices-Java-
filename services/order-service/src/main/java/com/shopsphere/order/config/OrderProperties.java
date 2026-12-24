package com.shopsphere.order.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** order.*: how long a PENDING order lives, cart limits and the URLs of the services order-service calls. */
@ConfigurationProperties(prefix = "order")
public record OrderProperties(
        @DefaultValue("14m") Duration pendingTtl,
        @DefaultValue("50") int maxCartLines,
        @DefaultValue("100") int maxItemQuantity,
        @DefaultValue("http://product-service") String productServiceUrl,
        @DefaultValue("http://user-service") String userServiceUrl,
        @DefaultValue("http://inventory-service") String inventoryServiceUrl
) {
}
