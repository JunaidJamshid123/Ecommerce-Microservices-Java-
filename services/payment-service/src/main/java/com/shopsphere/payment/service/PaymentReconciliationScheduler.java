package com.shopsphere.payment.service;

import com.shopsphere.payment.config.PaymentProperties;
import com.shopsphere.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Background job: retries order confirmation for paid orders order-service missed, and fails payments stuck in PROCESSING. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "payment.reconciliation.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentReconciliationScheduler {

    private static final Limit BATCH = Limit.of(100);

    private final PaymentRepository paymentRepository;
    private final PaymentSettlement settlement;
    private final PaymentProperties properties;

    @Scheduled(fixedDelayString = "${payment.reconciliation.interval-ms:60000}",
            initialDelayString = "${payment.reconciliation.interval-ms:60000}")
    public void reconcile() {
        for (UUID id : paymentRepository.findUnconfirmedIds(BATCH)) {
            try {
                settlement.confirmOrder(id);
            } catch (RuntimeException ex) {
                log.warn("Could not reconcile payment {}: {}", id, ex.getMessage());
            }
        }
        Instant before = Instant.now().minus(properties.processingTimeout());
        int failed = 0;
        for (UUID id : paymentRepository.findStuckProcessingIds(before, BATCH)) {
            if (settlement.failStuck(id)) {
                failed++;
            }
        }
        if (failed > 0) {
            log.warn("Marked {} stuck payment(s) as FAILED", failed);
        }
    }
}
