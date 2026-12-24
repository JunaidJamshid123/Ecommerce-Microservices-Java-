package com.shopsphere.payment.entity;

import com.shopsphere.payment.enums.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One payment attempt for an order. Holds only the card brand and last four digits, never the card number. */
@Entity
@Table(name = "payments")
@Getter
@NoArgsConstructor
public class Payment {

    private static final int MAX_TEXT = 255;

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "order_number", nullable = false, length = 32, updatable = false)
    private String orderNumber;

    @Column(name = "user_id", nullable = false, length = 64, updatable = false)
    private String userId;

    @Column(name = "user_email", updatable = false)
    private String userEmail;

    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false)
    private String idempotencyKey;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "card_brand", nullable = false, length = 20, updatable = false)
    private String cardBrand;

    @Column(name = "card_last4", nullable = false, length = 4, updatable = false)
    private String cardLast4;

    @Column(name = "provider_reference", length = 64)
    private String providerReference;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "order_confirmed", nullable = false)
    private boolean orderConfirmed;

    @Column(name = "refund_reference", length = 64)
    private String refundReference;

    @Column(name = "refund_reason")
    private String refundReason;

    @Column(name = "refunded_by", length = 64)
    private String refundedBy;

    @Column(name = "refunded_at")
    private Instant refundedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Payment(UUID orderId, String orderNumber, String userId, String userEmail, String idempotencyKey,
                   BigDecimal amount, String currency, String cardBrand, String cardLast4) {
        this.id = UUID.randomUUID();
        this.orderId = orderId;
        this.orderNumber = orderNumber;
        this.userId = userId;
        this.userEmail = userEmail;
        this.idempotencyKey = idempotencyKey;
        this.amount = amount;
        this.currency = currency;
        this.cardBrand = cardBrand;
        this.cardLast4 = cardLast4;
        this.status = PaymentStatus.PROCESSING;
    }

    public void markSucceeded(String providerReference) {
        this.status = PaymentStatus.SUCCEEDED;
        this.providerReference = providerReference;
    }

    public void markFailed(String reason) {
        this.status = PaymentStatus.FAILED;
        this.failureReason = truncate(reason);
    }

    public void markOrderConfirmed() {
        this.orderConfirmed = true;
    }

    public void markRefunded(String refundReference, String reason, String refundedBy) {
        this.status = PaymentStatus.REFUNDED;
        this.refundReference = refundReference;
        this.refundReason = truncate(reason);
        this.refundedBy = refundedBy;
        this.refundedAt = Instant.now();
    }

    private static String truncate(String text) {
        return text == null || text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Payment other)) {
            return false;
        }
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return "Payment{id=" + id + ", orderNumber='" + orderNumber + "', status=" + status + "}";
    }
}
