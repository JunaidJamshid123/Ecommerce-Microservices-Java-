package com.shopsphere.order.dto.response;

import com.shopsphere.order.enums.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One row of an order list. */
public record OrderSummaryResponse(
        UUID id,
        String orderNumber,
        String userId,
        OrderStatus status,
        String currency,
        BigDecimal totalAmount,
        int itemCount,
        Instant createdAt
) {
}
