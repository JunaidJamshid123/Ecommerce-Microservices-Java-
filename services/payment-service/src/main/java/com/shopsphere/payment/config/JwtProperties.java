package com.shopsphere.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** security.jwt.*: user-token secret (verify), service-token secret (sign calls to order-service), issuer and service-token lifetime. */
@ConfigurationProperties(prefix = "security.jwt")
public record JwtProperties(
        String secret,
        String serviceSecret,
        @DefaultValue("shopsphere") String issuer,
        @DefaultValue("5m") Duration serviceTokenTtl
) {
}
