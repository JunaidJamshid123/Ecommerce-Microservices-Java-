package com.shopsphere.order.entity;

import com.shopsphere.order.enums.OrderStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * An order (table "orders"; named CustomerOrder because ORDER is an SQL keyword).
 * Its id doubles as the inventory reservation's orderId; every status change is recorded in its history.
 */
@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor
public class CustomerOrder {

    @Id
    private UUID id;

    @Column(name = "order_number", nullable = false, unique = true, length = 32, updatable = false)
    private String orderNumber;

    @Column(name = "user_id", nullable = false, length = 64, updatable = false)
    private String userId;

    @Column(name = "user_email", updatable = false)
    private String userEmail;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Embedded
    private ShippingAddress shippingAddress;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<OrderItem> items = new ArrayList<>();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt ASC, id ASC")
    private List<OrderStatusChange> history = new ArrayList<>();

    public CustomerOrder(UUID id, String orderNumber, String userId, String userEmail, String currency,
                         ShippingAddress shippingAddress, Instant expiresAt) {
        this.id = id;
        this.orderNumber = orderNumber;
        this.userId = userId;
        this.userEmail = userEmail;
        this.currency = currency;
        this.shippingAddress = shippingAddress;
        this.expiresAt = expiresAt;
        this.status = OrderStatus.PENDING;
        this.history.add(new OrderStatusChange(this, null, OrderStatus.PENDING, userId, "Order placed"));
    }

    public void addItem(String productId, String sku, String productName, BigDecimal unitPrice, int quantity) {
        OrderItem item = new OrderItem(this, productId, sku, productName, unitPrice, quantity);
        items.add(item);
        totalAmount = totalAmount.add(item.getLineTotal());
    }

    /** Moves to the target status and records who did it; only PENDING orders keep an expiry time. */
    public void changeStatus(OrderStatus target, String changedBy, String note) {
        history.add(new OrderStatusChange(this, status, target, changedBy, note));
        status = target;
        if (target != OrderStatus.PENDING) {
            expiresAt = null;
        }
    }

    public boolean isExpiredAt(Instant now) {
        return status == OrderStatus.PENDING && expiresAt != null && !expiresAt.isAfter(now);
    }

    public int itemCount() {
        return items.stream().mapToInt(OrderItem::getQuantity).sum();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CustomerOrder other)) {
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
        return "CustomerOrder{orderNumber='" + orderNumber + "', status=" + status + "}";
    }
}
