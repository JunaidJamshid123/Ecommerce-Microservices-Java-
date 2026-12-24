package com.shopsphere.notification.entity;

import com.shopsphere.notification.enums.NotificationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** What was (or wasn't) sent for one event: recipient, content, status and how many attempts it took. */
@Entity
@Table(name = "notifications")
@Getter
@NoArgsConstructor
public class Notification {

    private static final int MAX_ERROR = 500;

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true, updatable = false)
    private UUID eventId;

    @Column(name = "event_type", nullable = false, length = 64, updatable = false)
    private String eventType;

    @Column(name = "source", length = 64, updatable = false)
    private String source;

    @Column(name = "user_id", length = 64, updatable = false)
    private String userId;

    @Column(name = "channel", nullable = false, length = 20, updatable = false)
    private String channel = "EMAIL";

    @Column(name = "recipient")
    private String recipient;

    @Column(name = "subject")
    private String subject;

    @Column(name = "body", columnDefinition = "text")
    private String body;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 20)
    private NotificationStatus status;

    @Column(name = "error", length = MAX_ERROR)
    private String error;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "occurred_at", updatable = false)
    private Instant occurredAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    public Notification(UUID eventId, String eventType, String source, String userId, Instant occurredAt) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.eventType = eventType;
        this.source = source;
        this.userId = userId;
        this.occurredAt = occurredAt;
    }

    public void content(String recipient, String subject, String body) {
        this.recipient = recipient;
        this.subject = subject;
        this.body = body;
    }

    public void markSent(int attempts) {
        this.status = NotificationStatus.SENT;
        this.attempts = attempts;
        this.sentAt = Instant.now();
        this.error = null;
    }

    public void markSkipped(String reason) {
        this.status = NotificationStatus.SKIPPED;
        this.error = truncate(reason);
    }

    public void markFailed(String error, int attempts) {
        this.status = NotificationStatus.FAILED;
        this.error = truncate(error);
        this.attempts = attempts;
    }

    private static String truncate(String text) {
        return text == null || text.length() <= MAX_ERROR ? text : text.substring(0, MAX_ERROR);
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Notification other && id != null && Objects.equals(id, other.id));
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
