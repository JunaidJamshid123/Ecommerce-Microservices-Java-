package com.shopsphere.order.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** security.jwt.*: user-token secret, service-token secret (signs calls to inventory, verifies calls from payment), issuer, service-token lifetime. */
@ConfigurationProperties(prefix = "security.jwt")
public record JwtProperties(
        String secret,
        String serviceSecret,
        @DefaultValue("shopsphere") String issuer,
        @DefaultValue("5m") Duration serviceTokenTtl
) {
}
