package com.shopsphere.inventory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Binds security.jwt.*: the user-token secret (shared with user-service) and the service-token secret (shared with order-service). */
@ConfigurationProperties(prefix = "security.jwt")
public record JwtProperties(
        String secret,
        String serviceSecret,
        @DefaultValue("shopsphere") String issuer
) {
}
