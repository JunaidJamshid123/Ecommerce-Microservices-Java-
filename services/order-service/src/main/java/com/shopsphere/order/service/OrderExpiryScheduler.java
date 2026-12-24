package com.shopsphere.order.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/** Background job that expires PENDING orders nobody confirmed in time and releases their stock. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "order.expiry.enabled", havingValue = "true", matchIfMissing = true)
public class OrderExpiryScheduler {

    private static final int BATCH_SIZE = 100;

    private final OrderService orderService;

    @Scheduled(fixedDelayString = "${order.expiry.interval-ms:60000}",
            initialDelayString = "${order.expiry.interval-ms:60000}")
    public void expireOrders() {
        List<UUID> ids = orderService.findExpiredOrderIds(BATCH_SIZE);
        int expired = 0;
        for (UUID id : ids) {
            try {
                if (orderService.expireOrder(id)) {
                    expired++;
                }
            } catch (RuntimeException ex) {
                log.warn("Could not expire order {}: {}", id, ex.getMessage());
            }
        }
        if (expired > 0) {
            log.info("Expired {} order(s)", expired);
        }
    }
}
