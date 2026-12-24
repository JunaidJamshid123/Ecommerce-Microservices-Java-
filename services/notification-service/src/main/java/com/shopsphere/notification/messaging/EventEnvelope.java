package com.shopsphere.notification.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** The JSON every publisher sends: event id and type, who it concerns, and event-specific data. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventEnvelope(UUID eventId, String eventType, Instant occurredAt, String source, String userId,
                            String email, Map<String, Object> data) {

    public String text(String key) {
        Object value = data == null ? null : data.get(key);
        return value == null ? "" : String.valueOf(value);
    }
}
