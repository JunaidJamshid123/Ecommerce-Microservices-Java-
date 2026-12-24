package com.shopsphere.inventory.entity;

import com.shopsphere.inventory.enums.MovementType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Objects;

/** Audit row for each stock change: the signed quantity and the totals after it. */
@Entity
@Table(name = "stock_movements")
@Getter
@NoArgsConstructor
public class StockMovement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false, length = 64, updatable = false)
    private String productId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private MovementType type;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    @Column(name = "quantity_on_hand_after", nullable = false, updatable = false)
    private int quantityOnHandAfter;

    @Column(name = "quantity_reserved_after", nullable = false, updatable = false)
    private int quantityReservedAfter;

    @Column(name = "reason", length = 255, updatable = false)
    private String reason;

    @Column(name = "reference_id", length = 64, updatable = false)
    private String referenceId;

    @Column(name = "performed_by", length = 64, updatable = false)
    private String performedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public StockMovement(InventoryItem item, MovementType type, int quantity, String reason,
                         String referenceId, String performedBy) {
        this.productId = item.getProductId();
        this.type = type;
        this.quantity = quantity;
        this.quantityOnHandAfter = item.getQuantityOnHand();
        this.quantityReservedAfter = item.getQuantityReserved();
        this.reason = reason;
        this.referenceId = referenceId;
        this.performedBy = performedBy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof StockMovement other)) {
            return false;
        }
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
