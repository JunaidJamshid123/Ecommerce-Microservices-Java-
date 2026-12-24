package com.shopsphere.order.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Body of PUT /api/cart/items/{productId}: the quantity the cart should hold (the upper limit is a setting). */
public record SetCartItemRequest(@NotNull @Min(1) Integer quantity) {
}
