package com.shopsphere.payment.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The order fields payment-service reads from order-service. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderSnapshot(UUID id, String orderNumber, String userId, String userEmail, String status, String currency,
                            BigDecimal totalAmount, Instant expiresAt) {
}
