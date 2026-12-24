package com.shopsphere.notification.dto.response;

import com.shopsphere.notification.enums.NotificationStatus;

import java.time.Instant;
import java.util.UUID;

/** A notification as returned by the API. */
public record NotificationResponse(
        UUID id,
        UUID eventId,
        String eventType,
        String source,
        String userId,
        String channel,
        String recipient,
        String subject,
        String body,
        NotificationStatus status,
        String error,
        int attempts,
        Instant occurredAt,
        Instant createdAt,
        Instant sentAt
) {
}
