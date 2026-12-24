package com.shopsphere.order.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Body of POST /api/orders/checkout: which of the user's saved addresses to ship to. */
public record CheckoutRequest(@NotNull UUID addressId) {
}
