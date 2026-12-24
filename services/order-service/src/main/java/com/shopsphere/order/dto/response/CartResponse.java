package com.shopsphere.order.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** The cart with its lines and totals; an empty cart has no currency. */
public record CartResponse(
        List<Item> items,
        String currency,
        int totalQuantity,
        BigDecimal subtotal,
        Instant updatedAt
) {

    public record Item(String productId, String sku, String productName, BigDecimal unitPrice,
                       int quantity, BigDecimal lineTotal) {
    }

    public static CartResponse empty() {
        return new CartResponse(List.of(), null, 0, BigDecimal.ZERO, null);
    }
}
