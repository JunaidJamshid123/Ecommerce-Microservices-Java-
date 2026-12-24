package com.shopsphere.order.controller;

import com.shopsphere.order.dto.request.UpdateOrderStatusRequest;
import com.shopsphere.order.dto.response.OrderResponse;
import com.shopsphere.order.dto.response.OrderSummaryResponse;
import com.shopsphere.order.dto.response.PageResponse;
import com.shopsphere.order.enums.OrderStatus;
import com.shopsphere.order.security.CurrentUser;
import com.shopsphere.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Order management for ADMIN and MANAGER. */
@Tag(name = "Admin orders", description = "All orders and status changes (ADMIN or MANAGER)")
@RestController
@RequestMapping("/api/admin/orders")
@RequiredArgsConstructor
public class AdminOrderController {

    private final OrderService orderService;

    @Operation(summary = "List orders", description = "Optionally filtered by status; newest first.")
    @GetMapping
    public PageResponse<OrderSummaryResponse> listOrders(@RequestParam(required = false) OrderStatus status,
                                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return orderService.listOrders(status, page, size);
    }

    @Operation(summary = "Get any order")
    @GetMapping("/{orderId}")
    public OrderResponse getOrder(@PathVariable UUID orderId) {
        return orderService.getOrder(orderId);
    }

    @Operation(summary = "Change an order's status",
            description = "PENDING→CONFIRMED (confirms stock; stands in for payment for now), PENDING→CANCELLED (releases stock), CONFIRMED→SHIPPED, SHIPPED→DELIVERED.")
    @PatchMapping("/{orderId}/status")
    public OrderResponse updateStatus(@PathVariable UUID orderId, @Valid @RequestBody UpdateOrderStatusRequest request) {
        return orderService.updateStatus(orderId, request.status(), request.note(), CurrentUser.id());
    }
}
