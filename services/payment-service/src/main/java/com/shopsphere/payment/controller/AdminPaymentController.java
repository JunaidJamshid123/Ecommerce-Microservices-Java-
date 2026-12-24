package com.shopsphere.payment.controller;

import com.shopsphere.payment.dto.request.RefundRequest;
import com.shopsphere.payment.dto.response.PageResponse;
import com.shopsphere.payment.dto.response.PaymentResponse;
import com.shopsphere.payment.enums.PaymentStatus;
import com.shopsphere.payment.security.CurrentUser;
import com.shopsphere.payment.service.PaymentService;
import com.shopsphere.payment.service.PaymentSettlement;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Payment administration for ADMIN and MANAGER: listing and refunds. */
@Tag(name = "Admin payments", description = "All payments and refunds (ADMIN or MANAGER)")
@RestController
@RequestMapping("/api/admin/payments")
@RequiredArgsConstructor
public class AdminPaymentController {

    private final PaymentService paymentService;
    private final PaymentSettlement settlement;

    @Operation(summary = "List payments", description = "Optionally filtered by status and order; newest first.")
    @GetMapping
    public PageResponse<PaymentResponse> listPayments(@RequestParam(required = false) PaymentStatus status,
                                                      @RequestParam(required = false) UUID orderId,
                                                      @RequestParam(defaultValue = "0") @Min(0) int page,
                                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return paymentService.listPayments(status, orderId, page, size);
    }

    @Operation(summary = "Get any payment")
    @GetMapping("/{paymentId}")
    public PaymentResponse getPayment(@PathVariable UUID paymentId) {
        return paymentService.getPayment(paymentId);
    }

    @Operation(summary = "Refund a payment",
            description = "Only SUCCEEDED payments of orders that have not shipped: the order becomes REFUNDED and its stock goes back. Repeating is a no-op.")
    @PostMapping("/{paymentId}/refund")
    public PaymentResponse refund(@PathVariable UUID paymentId, @Valid @RequestBody RefundRequest request) {
        return settlement.refund(paymentId, request.reason(), CurrentUser.id());
    }
}
