package com.shopsphere.payment.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Body of POST /api/payments: the order to pay and the card to charge (the amount always comes from order-service). */
public record CreatePaymentRequest(@NotNull UUID orderId, @NotNull @Valid CardDetails card) {
}
