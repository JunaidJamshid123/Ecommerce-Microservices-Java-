package com.shopsphere.payment.service;

import com.shopsphere.payment.client.OrderClient;
import com.shopsphere.payment.client.OrderSnapshot;
import com.shopsphere.payment.dto.request.CardDetails;
import com.shopsphere.payment.dto.request.CreatePaymentRequest;
import com.shopsphere.payment.dto.response.PageResponse;
import com.shopsphere.payment.dto.response.PaymentResponse;
import com.shopsphere.payment.entity.Payment;
import com.shopsphere.payment.enums.PaymentStatus;
import com.shopsphere.payment.exception.BadRequestException;
import com.shopsphere.payment.exception.ConflictException;
import com.shopsphere.payment.exception.ResourceNotFoundException;
import com.shopsphere.payment.mapper.PaymentMapper;
import com.shopsphere.payment.repository.PaymentRepository;
import com.shopsphere.payment.security.AuthenticatedUser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Paying for an order: idempotent per (user, Idempotency-Key), amount taken from order-service, at most one live
 * payment per order. The charge runs outside any database transaction; each state change is its own short transaction.
 */
@Slf4j
@Service
public class PaymentService {

    private static final String PENDING = "PENDING";
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt");

    private final PaymentRepository paymentRepository;
    private final OrderClient orderClient;
    private final FakePaymentProvider provider;
    private final PaymentSettlement settlement;
    private final PaymentEvents events;
    private final TransactionTemplate transaction;

    public PaymentService(PaymentRepository paymentRepository, OrderClient orderClient, FakePaymentProvider provider,
                          PaymentSettlement settlement, PaymentEvents events, PlatformTransactionManager transactionManager) {
        this.paymentRepository = paymentRepository;
        this.orderClient = orderClient;
        this.provider = provider;
        this.settlement = settlement;
        this.events = events;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public record PayResult(PaymentResponse payment, boolean created) {
    }

    public PayResult pay(AuthenticatedUser user, String idempotencyKey, CreatePaymentRequest request) {
        var replay = paymentRepository.findByUserIdAndIdempotencyKey(user.id(), idempotencyKey);
        if (replay.isPresent()) {
            return replayOf(replay.get(), request.orderId());
        }

        OrderSnapshot order = orderClient.getOrder(request.orderId());
        if (!user.id().equals(order.userId())) {
            throw ResourceNotFoundException.of("Order", request.orderId());
        }
        if (!PENDING.equals(order.status())) {
            throw new ConflictException("Order is " + order.status() + " and cannot be paid.");
        }
        if (order.expiresAt() != null && !order.expiresAt().isAfter(Instant.now())) {
            throw new ConflictException("This order has expired and can no longer be paid.");
        }
        validateCard(request.card());

        Payment payment = new Payment(order.id(), order.orderNumber(), user.id(), order.userEmail(), idempotencyKey, order.totalAmount(),
                order.currency(), FakePaymentProvider.brandOf(request.card().number()), request.card().last4());
        try {
            transaction.executeWithoutResult(status -> paymentRepository.saveAndFlush(payment));
        } catch (DataIntegrityViolationException ex) {
            return paymentRepository.findByUserIdAndIdempotencyKey(user.id(), idempotencyKey)
                    .map(existing -> replayOf(existing, request.orderId()))
                    .orElseThrow(() -> new ConflictException("This order already has a payment in progress or completed."));
        }

        FakePaymentProvider.ChargeResult charge = provider.charge(request.card(), payment.getAmount(), payment.getCurrency());
        if (!charge.succeeded()) {
            update(payment.getId(), p -> {
                p.markFailed(charge.failureReason());
                events.failed(p);
            });
            log.info("Payment {} for order {} failed: {}", payment.getId(), order.orderNumber(), charge.failureReason());
        } else {
            update(payment.getId(), p -> {
                p.markSucceeded(charge.reference());
                events.succeeded(p);
            });
            log.info("Payment {} for order {} succeeded ({} {})", payment.getId(), order.orderNumber(),
                    payment.getAmount(), payment.getCurrency());
            settlement.confirmOrder(payment.getId());
        }
        return new PayResult(PaymentMapper.toResponse(paymentRepository.findById(payment.getId()).orElseThrow()), true);
    }

    @Transactional(readOnly = true)
    public PaymentResponse getMyPayment(String userId, UUID paymentId) {
        return paymentRepository.findByIdAndUserId(paymentId, userId)
                .map(PaymentMapper::toResponse)
                .orElseThrow(() -> ResourceNotFoundException.of("Payment", paymentId));
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> listMyPayments(String userId, UUID orderId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size, NEWEST_FIRST);
        return PageResponse.from((orderId == null
                ? paymentRepository.findByUserId(userId, pageable)
                : paymentRepository.findByUserIdAndOrderId(userId, orderId, pageable)).map(PaymentMapper::toResponse));
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> listPayments(PaymentStatus status, UUID orderId, int page, int size) {
        return PageResponse.from(paymentRepository.search(status, orderId, PageRequest.of(page, size, NEWEST_FIRST))
                .map(PaymentMapper::toResponse));
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .map(PaymentMapper::toResponse)
                .orElseThrow(() -> ResourceNotFoundException.of("Payment", paymentId));
    }

    private PayResult replayOf(Payment existing, UUID requestedOrderId) {
        if (!existing.getOrderId().equals(requestedOrderId)) {
            throw new ConflictException("This Idempotency-Key was already used for a different order.");
        }
        return new PayResult(PaymentMapper.toResponse(existing), false);
    }

    private void update(UUID paymentId, Consumer<Payment> change) {
        transaction.executeWithoutResult(status -> {
            Payment payment = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
            change.accept(payment);
        });
    }

    private static void validateCard(CardDetails card) {
        if (!luhnValid(card.number())) {
            throw new BadRequestException("Card number is not valid.");
        }
        if (YearMonth.of(card.expiryYear(), card.expiryMonth()).isBefore(YearMonth.now(ZoneOffset.UTC))) {
            throw new BadRequestException("Card has expired.");
        }
    }

    private static boolean luhnValid(String number) {
        int sum = 0;
        boolean doubleIt = false;
        for (int i = number.length() - 1; i >= 0; i--) {
            int digit = number.charAt(i) - '0';
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }
}
