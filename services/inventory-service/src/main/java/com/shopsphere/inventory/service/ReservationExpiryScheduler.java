package com.shopsphere.inventory.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/** Background job that expires reservations nobody confirmed or released in time. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "inventory.reservation-expiry.enabled", havingValue = "true", matchIfMissing = true)
public class ReservationExpiryScheduler {

    private static final int BATCH_SIZE = 100;

    private final ReservationService reservationService;

    @Scheduled(fixedDelayString = "${inventory.reservation-expiry.interval-ms:60000}",
            initialDelayString = "${inventory.reservation-expiry.interval-ms:60000}")
    public void expireReservations() {
        List<Long> ids = reservationService.findExpiredReservationIds(BATCH_SIZE);
        int expired = 0;
        for (Long id : ids) {
            try {
                if (reservationService.expireReservation(id)) {
                    expired++;
                }
            } catch (RuntimeException ex) {
                log.warn("Could not expire reservation {}: {}", id, ex.getMessage());
            }
        }
        if (expired > 0) {
            log.info("Expired {} reservation(s)", expired);
        }
    }
}
