package com.shopsphere.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** payment.*: order-service URL and how long a payment may stay PROCESSING before it is marked FAILED. */
@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(
        @DefaultValue("http://order-service") String orderServiceUrl,
        @DefaultValue("10m") Duration processingTimeout
) {
}
