package com.shopsphere.payment.service;

import com.shopsphere.payment.client.OrderClient;
import com.shopsphere.payment.dto.response.PaymentResponse;
import com.shopsphere.payment.entity.Payment;
import com.shopsphere.payment.enums.PaymentStatus;
import com.shopsphere.payment.exception.ConflictException;
import com.shopsphere.payment.exception.ResourceNotFoundException;
import com.shopsphere.payment.exception.ServiceUnavailableException;
import com.shopsphere.payment.mapper.PaymentMapper;
import com.shopsphere.payment.repository.PaymentRepository;
import com.shopsphere.payment.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * What happens after money moves, each step under a row lock on the payment: telling order-service
 * about a successful charge (refunding automatically if the order can't be confirmed) and admin refunds.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentSettlement {

    private final PaymentRepository paymentRepository;
    private final OrderClient orderClient;
    private final FakePaymentProvider provider;
    private final PaymentEvents events;

    /** Confirms the order for a SUCCEEDED payment. If order-service is down, the payment waits for the reconciliation job. */
    @Transactional
    public void confirmOrder(UUID paymentId) {
        Payment payment = lock(paymentId);
        if (payment.getStatus() != PaymentStatus.SUCCEEDED || payment.isOrderConfirmed()) {
            return;
        }
        try {
            orderClient.paymentSucceeded(payment.getOrderId(), payment.getId());
            payment.markOrderConfirmed();
        } catch (ConflictException ex) {
            payment.markRefunded(provider.refund(payment.getProviderReference()),
                    "Automatic refund: " + ex.getMessage(), CurrentUser.SYSTEM);
            events.refunded(payment);
            log.warn("Payment {} refunded automatically: {}", paymentId, ex.getMessage());
        } catch (ServiceUnavailableException ex) {
            log.warn("Order for payment {} not confirmed yet, will retry: {}", paymentId, ex.getMessage());
        }
    }

    /** Admin refund: order-service first (CONFIRMED → REFUNDED, stock back; 409 once shipped), then the money. */
    @Transactional
    public PaymentResponse refund(UUID paymentId, String reason, String refundedBy) {
        Payment payment = lock(paymentId);
        if (payment.getStatus() == PaymentStatus.REFUNDED) {
            return PaymentMapper.toResponse(payment);
        }
        if (payment.getStatus() != PaymentStatus.SUCCEEDED) {
            throw new ConflictException("Only succeeded payments can be refunded; this payment is " + payment.getStatus() + ".");
        }
        if (payment.isOrderConfirmed()) {
            orderClient.refund(payment.getOrderId(), payment.getId(), reason);
        }
        payment.markRefunded(provider.refund(payment.getProviderReference()), reason, refundedBy);
        events.refunded(payment);
        log.info("Payment {} refunded by {}", paymentId, refundedBy);
        return PaymentMapper.toResponse(paymentRepository.saveAndFlush(payment));
    }

    /** Marks a payment stuck in PROCESSING (e.g. the service stopped mid-charge) as FAILED. */
    @Transactional
    public boolean failStuck(UUID paymentId) {
        Payment payment = lock(paymentId);
        if (payment.getStatus() != PaymentStatus.PROCESSING) {
            return false;
        }
        payment.markFailed("Payment timed out");
        events.failed(payment);
        return true;
    }

    private Payment lock(UUID paymentId) {
        return paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> ResourceNotFoundException.of("Payment", paymentId));
    }
}
