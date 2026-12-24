package com.shopsphere.payment.service;

import com.shopsphere.payment.entity.Payment;
import com.shopsphere.payment.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/** Turns payment changes into outbox events: PaymentSucceeded, PaymentFailed, PaymentRefunded. */
@Component
@RequiredArgsConstructor
public class PaymentEvents {

    private final OutboxService outboxService;

    public void succeeded(Payment payment) {
        record("PaymentSucceeded", "payment.succeeded", payment, data(payment));
    }

    public void failed(Payment payment) {
        Map<String, Object> data = data(payment);
        data.put("failureReason", payment.getFailureReason());
        record("PaymentFailed", "payment.failed", payment, data);
    }

    public void refunded(Payment payment) {
        Map<String, Object> data = data(payment);
        data.put("refundReason", payment.getRefundReason());
        data.put("refundedBy", payment.getRefundedBy());
        record("PaymentRefunded", "payment.refunded", payment, data);
    }

    private void record(String type, String routingKey, Payment payment, Map<String, Object> data) {
        outboxService.record(type, routingKey, payment.getId().toString(), payment.getUserId(), payment.getUserEmail(), data);
    }

    private static Map<String, Object> data(Payment payment) {
        Map<String, Object> data = new HashMap<>();
        data.put("paymentId", payment.getId());
        data.put("orderId", payment.getOrderId());
        data.put("orderNumber", payment.getOrderNumber());
        data.put("amount", payment.getAmount());
        data.put("currency", payment.getCurrency());
        data.put("cardBrand", payment.getCardBrand());
        data.put("cardLast4", payment.getCardLast4());
        data.put("status", payment.getStatus());
        return data;
    }
}
