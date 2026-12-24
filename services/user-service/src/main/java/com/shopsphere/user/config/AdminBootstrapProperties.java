package com.shopsphere.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Optional ADMIN_EMAIL / ADMIN_PASSWORD used to create the first admin account at startup. */
@ConfigurationProperties(prefix = "shopsphere.admin")
public record AdminBootstrapProperties(String email, String password) {

    public boolean isConfigured() {
        return email != null && !email.isBlank() && password != null && !password.isBlank();
    }
}
