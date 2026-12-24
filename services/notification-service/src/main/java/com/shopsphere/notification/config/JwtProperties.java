package com.shopsphere.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** security.jwt.*: the user-token secret and issuer used to verify access tokens. */
@ConfigurationProperties(prefix = "security.jwt")
public record JwtProperties(String secret, @DefaultValue("shopsphere") String issuer) {
}
