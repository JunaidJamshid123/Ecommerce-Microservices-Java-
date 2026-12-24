package com.shopsphere.order.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Body of the /internal payment callbacks: which payment, and an optional reason (refunds). */
public record OrderPaymentRequest(@NotNull UUID paymentId, @Size(max = 200) String reason) {
}
