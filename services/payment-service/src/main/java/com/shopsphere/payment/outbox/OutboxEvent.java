package com.shopsphere.payment.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** An event waiting to be (or already) published to RabbitMQ, written in the same transaction as the change it describes. */
@Entity
@Table(name = "outbox_events")
@Getter
@NoArgsConstructor
public class OutboxEvent {

    private static final int MAX_ERROR = 500;

    @Id
    private UUID id;

    @Column(name = "event_type", nullable = false, length = 64, updatable = false)
    private String eventType;

    @Column(name = "routing_key", nullable = false, length = 64, updatable = false)
    private String routingKey;

    @Column(name = "aggregate_id", nullable = false, length = 64, updatable = false)
    private String aggregateId;

    @Column(name = "payload", nullable = false, columnDefinition = "text", updatable = false)
    private String payload;

    @Column(name = "traceparent", length = 64, updatable = false)
    private String traceparent;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR)
    private String lastError;

    OutboxEvent(UUID id, String eventType, String routingKey, String aggregateId, String payload, String traceparent) {
        this.id = id;
        this.eventType = eventType;
        this.routingKey = routingKey;
        this.aggregateId = aggregateId;
        this.payload = payload;
        this.traceparent = traceparent;
        this.createdAt = Instant.now();
    }

    void markPublished() {
        attempts++;
        publishedAt = Instant.now();
        lastError = null;
    }

    void markFailed(String error) {
        attempts++;
        lastError = error == null || error.length() <= MAX_ERROR ? error : error.substring(0, MAX_ERROR);
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof OutboxEvent other && id != null && Objects.equals(id, other.id));
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
