package com.shopsphere.payment.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of POST /api/admin/payments/{id}/refund. */
public record RefundRequest(@NotBlank @Size(max = 200) String reason) {
}
