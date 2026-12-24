package com.shopsphere.payment.dto.response;

import com.shopsphere.payment.enums.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A payment as returned by the API: no card data beyond brand and last four digits. */
public record PaymentResponse(
        UUID id,
        UUID orderId,
        String orderNumber,
        String userId,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        String cardBrand,
        String cardLast4,
        String providerReference,
        String failureReason,
        boolean orderConfirmed,
        String refundReason,
        String refundedBy,
        Instant refundedAt,
        Instant createdAt,
        Instant updatedAt
) {
}
