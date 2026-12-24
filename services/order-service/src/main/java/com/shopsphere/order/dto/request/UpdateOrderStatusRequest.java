package com.shopsphere.order.dto.request;

import com.shopsphere.order.enums.OrderStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Body of PATCH /api/admin/orders/{id}/status: the target status and an optional note for the history. */
public record UpdateOrderStatusRequest(@NotNull OrderStatus status, @Size(max = 255) String note) {
}
