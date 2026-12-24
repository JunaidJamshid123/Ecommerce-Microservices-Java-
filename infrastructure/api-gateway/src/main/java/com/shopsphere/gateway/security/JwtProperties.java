package com.shopsphere.gateway.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Binds security.jwt.*: the shared Base64 signing secret and the expected issuer. */
@ConfigurationProperties(prefix = "security.jwt")
public record JwtProperties(
        String secret,
        @DefaultValue("shopsphere") String issuer
) {
}
