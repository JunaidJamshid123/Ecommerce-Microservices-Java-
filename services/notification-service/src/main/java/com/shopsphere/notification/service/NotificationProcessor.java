package com.shopsphere.notification.service;

import com.shopsphere.notification.entity.Notification;
import com.shopsphere.notification.enums.NotificationStatus;
import com.shopsphere.notification.messaging.EventEnvelope;
import com.shopsphere.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Handles one event: skips it if it was already handled (idempotent by eventId), renders the email, sends it and
 * records the outcome. Exceptions from sending propagate so the listener can retry.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationProcessor {

    private final NotificationRepository notificationRepository;
    private final EmailComposer composer;
    private final EmailSender sender;

    @Transactional
    public void process(EventEnvelope event, int attempt) {
        Notification notification = notificationRepository.findByEventId(event.eventId()).orElse(null);
        if (notification != null && notification.getStatus() != NotificationStatus.FAILED) {
            log.info("Duplicate {} {} ignored (already {})", event.eventType(), event.eventId(), notification.getStatus());
            return;
        }
        if (notification == null) {
            notification = new Notification(event.eventId(), event.eventType(), event.source(), event.userId(), event.occurredAt());
        }

        Optional<EmailComposer.Email> email = composer.compose(event);
        if (email.isEmpty()) {
            notification.markSkipped("No email template for " + event.eventType());
        } else if (event.email() == null || event.email().isBlank()) {
            notification.content(null, email.get().subject(), email.get().body());
            notification.markSkipped("No recipient address");
        } else {
            notification.content(event.email(), email.get().subject(), email.get().body());
            sender.send(event.email(), email.get().subject(), email.get().body(), event.eventType());
            notification.markSent(attempt);
            log.info("Sent {} email for event {}", event.eventType(), event.eventId());
        }
        notificationRepository.save(notification);
    }

    /** Called when the listener gives up: keeps a FAILED row so admins can see what was never sent. */
    @Transactional
    public void recordFailure(EventEnvelope event, String error, int attempts) {
        Notification notification = notificationRepository.findByEventId(event.eventId())
                .orElseGet(() -> new Notification(event.eventId(), event.eventType(), event.source(), event.userId(), event.occurredAt()));
        composer.compose(event).ifPresent(email -> notification.content(event.email(), email.subject(), email.body()));
        notification.markFailed(error, attempts);
        notificationRepository.save(notification);
    }
}
