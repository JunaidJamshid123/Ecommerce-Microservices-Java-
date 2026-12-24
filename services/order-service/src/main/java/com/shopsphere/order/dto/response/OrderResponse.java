package com.shopsphere.order.dto.response;

import com.shopsphere.order.enums.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Full order: lines, shipping address and status history. */
public record OrderResponse(
        UUID id,
        String orderNumber,
        String userId,
        String userEmail,
        OrderStatus status,
        String currency,
        BigDecimal totalAmount,
        List<Item> items,
        ShippingAddress shippingAddress,
        Instant expiresAt,
        List<StatusChange> history,
        Instant createdAt,
        Instant updatedAt
) {

    public record Item(String productId, String sku, String productName, BigDecimal unitPrice,
                       int quantity, BigDecimal lineTotal) {
    }

    public record ShippingAddress(String addressLine, String city, String state, String country, String postalCode) {
    }

    public record StatusChange(OrderStatus fromStatus, OrderStatus toStatus, String changedBy, String note,
                               Instant changedAt) {
    }
}
