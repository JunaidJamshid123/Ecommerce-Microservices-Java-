package com.shopsphere.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** JWT settings: the Base64 signing secret and the access and refresh token lifetimes. */
@ConfigurationProperties(prefix = "security.jwt")
public record JwtProperties(
        String secret,
        @DefaultValue("shopsphere") String issuer,
        @DefaultValue("15m") Duration accessTokenExpiration,
        @DefaultValue("7d") Duration refreshTokenExpiration
) {
}
