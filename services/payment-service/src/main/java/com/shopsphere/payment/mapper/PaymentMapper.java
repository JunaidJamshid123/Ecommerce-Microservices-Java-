package com.shopsphere.payment.mapper;

import com.shopsphere.payment.dto.response.PaymentResponse;
import com.shopsphere.payment.entity.Payment;

/** Maps payments to API responses. */
public final class PaymentMapper {

    private PaymentMapper() {
    }

    public static PaymentResponse toResponse(Payment payment) {
        return new PaymentResponse(payment.getId(), payment.getOrderId(), payment.getOrderNumber(), payment.getUserId(),
                payment.getAmount(), payment.getCurrency(), payment.getStatus(), payment.getCardBrand(),
                payment.getCardLast4(), payment.getProviderReference(), payment.getFailureReason(),
                payment.isOrderConfirmed(), payment.getRefundReason(), payment.getRefundedBy(), payment.getRefundedAt(),
                payment.getCreatedAt(), payment.getUpdatedAt());
    }
}
