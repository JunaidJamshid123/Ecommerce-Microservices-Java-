package com.shopsphere.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** notification.*: sender address, how often a failing message is retried and how long to wait between tries. */
@ConfigurationProperties(prefix = "notification")
public record NotificationProperties(
        @DefaultValue("ShopSphere <no-reply@shopsphere.local>") String mailFrom,
        @DefaultValue("3") int maxRetries,
        @DefaultValue("10s") Duration retryDelay
) {
}
