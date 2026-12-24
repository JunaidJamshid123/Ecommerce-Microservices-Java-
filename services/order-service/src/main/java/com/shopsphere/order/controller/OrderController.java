package com.shopsphere.order.controller;

import com.shopsphere.order.dto.request.CheckoutRequest;
import com.shopsphere.order.dto.response.OrderResponse;
import com.shopsphere.order.dto.response.OrderSummaryResponse;
import com.shopsphere.order.dto.response.PageResponse;
import com.shopsphere.order.security.CurrentUser;
import com.shopsphere.order.service.CheckoutService;
import com.shopsphere.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/** Checkout and the caller's own orders. */
@Tag(name = "Orders", description = "Checkout, my order history and cancelling a pending order")
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final CheckoutService checkoutService;
    private final OrderService orderService;

    @Operation(summary = "Check out my cart", description = "Re-reads prices, reserves all stock (409 with 'unavailable' if short) and creates a PENDING order.")
    @PostMapping("/checkout")
    public ResponseEntity<OrderResponse> checkout(@Valid @RequestBody CheckoutRequest request) {
        OrderResponse order = checkoutService.checkout(CurrentUser.get(), request.addressId());
        return ResponseEntity.created(URI.create("/api/orders/" + order.id())).body(order);
    }

    @Operation(summary = "List my orders", description = "Newest first.")
    @GetMapping
    public PageResponse<OrderSummaryResponse> listMyOrders(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return orderService.listMyOrders(CurrentUser.id(), page, size);
    }

    @Operation(summary = "Get one of my orders")
    @GetMapping("/{orderId}")
    public OrderResponse getMyOrder(@PathVariable UUID orderId) {
        return orderService.getMyOrder(CurrentUser.id(), orderId);
    }

    @Operation(summary = "Cancel my order", description = "Only PENDING orders; the reserved stock is released.")
    @PostMapping("/{orderId}/cancel")
    public OrderResponse cancel(@PathVariable UUID orderId) {
        return orderService.cancelMyOrder(CurrentUser.id(), orderId);
    }
}
