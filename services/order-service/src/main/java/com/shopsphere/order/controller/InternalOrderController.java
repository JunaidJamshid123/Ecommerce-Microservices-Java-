package com.shopsphere.order.controller;

import com.shopsphere.order.dto.request.OrderPaymentRequest;
import com.shopsphere.order.dto.response.OrderResponse;
import com.shopsphere.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Service-to-service endpoints for payment-service (service token only; not routed by the gateway). */
@Tag(name = "Internal orders", description = "For payment-service; not routed by the gateway (call port 8083 with a service token)")
@RestController
@RequestMapping("/internal/orders")
@RequiredArgsConstructor
public class InternalOrderController {

    private final OrderService orderService;

    @Operation(summary = "Get an order", description = "payment-service reads the amount, owner and status before charging.")
    @GetMapping("/{orderId}")
    public OrderResponse getOrder(@PathVariable UUID orderId) {
        return orderService.getOrder(orderId);
    }

    @Operation(summary = "Payment succeeded", description = "PENDING → CONFIRMED and the stock is confirmed. Idempotent; 409 if the order expired or was cancelled.")
    @PostMapping("/{orderId}/payment-succeeded")
    public OrderResponse paymentSucceeded(@PathVariable UUID orderId, @Valid @RequestBody OrderPaymentRequest request) {
        return orderService.markPaid(orderId, request.paymentId());
    }

    @Operation(summary = "Refund", description = "CONFIRMED → REFUNDED and the stock goes back on hand. Idempotent; 409 once shipped.")
    @PostMapping("/{orderId}/refund")
    public OrderResponse refund(@PathVariable UUID orderId, @Valid @RequestBody OrderPaymentRequest request) {
        return orderService.refund(orderId, request.paymentId(), request.reason());
    }
}
