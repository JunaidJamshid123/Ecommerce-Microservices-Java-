package com.shopsphere.payment.controller;

import com.shopsphere.payment.dto.request.CreatePaymentRequest;
import com.shopsphere.payment.dto.response.PageResponse;
import com.shopsphere.payment.dto.response.PaymentResponse;
import com.shopsphere.payment.security.CurrentUser;
import com.shopsphere.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/** Paying for the caller's own orders and their payment history. */
@Tag(name = "Payments", description = "Pay for my PENDING order and see my payments")
@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @Operation(summary = "Pay for my order",
            description = "Requires an Idempotency-Key header: repeating the request with the same key returns the same payment (200). "
                    + "201 with status SUCCEEDED (order confirmed) or FAILED (declined; retry with a new key).")
    @PostMapping
    public ResponseEntity<PaymentResponse> pay(@RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
                                               @Valid @RequestBody CreatePaymentRequest request) {
        PaymentService.PayResult result = paymentService.pay(CurrentUser.get(), idempotencyKey.trim(), request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .location(URI.create("/api/payments/" + result.payment().id()))
                .body(result.payment());
    }

    @Operation(summary = "List my payments", description = "Newest first; optionally for one order.")
    @GetMapping
    public PageResponse<PaymentResponse> listMyPayments(@RequestParam(required = false) UUID orderId,
                                                        @RequestParam(defaultValue = "0") @Min(0) int page,
                                                        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return paymentService.listMyPayments(CurrentUser.id(), orderId, page, size);
    }

    @Operation(summary = "Get one of my payments")
    @GetMapping("/{paymentId}")
    public PaymentResponse getMyPayment(@PathVariable UUID paymentId) {
        return paymentService.getMyPayment(CurrentUser.id(), paymentId);
    }
}
