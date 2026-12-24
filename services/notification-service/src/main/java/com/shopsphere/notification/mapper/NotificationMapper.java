package com.shopsphere.notification.mapper;

import com.shopsphere.notification.dto.response.NotificationResponse;
import com.shopsphere.notification.entity.Notification;

/** Maps notifications to API responses. */
public final class NotificationMapper {

    private NotificationMapper() {
    }

    public static NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(n.getId(), n.getEventId(), n.getEventType(), n.getSource(), n.getUserId(),
                n.getChannel(), n.getRecipient(), n.getSubject(), n.getBody(), n.getStatus(), n.getError(),
                n.getAttempts(), n.getOccurredAt(), n.getCreatedAt(), n.getSentAt());
    }
}
