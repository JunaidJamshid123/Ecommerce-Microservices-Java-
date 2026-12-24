package com.shopsphere.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Stock record for one product. Every quantity change goes through its methods,
 * which keep 0 <= reserved <= on hand.
 */
@Entity
@Table(name = "inventory_items")
@Getter
@NoArgsConstructor
public class InventoryItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false, unique = true, length = 64, updatable = false)
    private String productId;

    @Setter
    @Column(name = "sku", nullable = false, length = 64)
    private String sku;

    @Column(name = "quantity_on_hand", nullable = false)
    private int quantityOnHand;

    @Column(name = "quantity_reserved", nullable = false)
    private int quantityReserved;

    @Setter
    @Column(name = "low_stock_threshold", nullable = false)
    private int lowStockThreshold;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public InventoryItem(String productId, String sku, int initialQuantity, int lowStockThreshold) {
        if (initialQuantity < 0) {
            throw new IllegalArgumentException("Initial quantity cannot be negative");
        }
        this.productId = productId;
        this.sku = sku;
        this.quantityOnHand = initialQuantity;
        this.quantityReserved = 0;
        this.lowStockThreshold = lowStockThreshold;
    }

    public int getQuantityAvailable() {
        return quantityOnHand - quantityReserved;
    }

    public boolean isLowStock() {
        return getQuantityAvailable() <= lowStockThreshold;
    }

    public void changeOnHand(int delta) {
        int newOnHand = quantityOnHand + delta;
        if (newOnHand < quantityReserved) {
            throw new IllegalStateException("On-hand quantity cannot drop below the reserved quantity");
        }
        quantityOnHand = newOnHand;
    }

    public void reserve(int quantity) {
        requirePositive(quantity);
        if (quantity > getQuantityAvailable()) {
            throw new IllegalStateException("Not enough stock available to reserve");
        }
        quantityReserved += quantity;
    }

    public void release(int quantity) {
        requirePositive(quantity);
        if (quantity > quantityReserved) {
            throw new IllegalStateException("Cannot release more than is reserved");
        }
        quantityReserved -= quantity;
    }

    public void commitReserved(int quantity) {
        requirePositive(quantity);
        if (quantity > quantityReserved) {
            throw new IllegalStateException("Cannot commit more than is reserved");
        }
        quantityReserved -= quantity;
        quantityOnHand -= quantity;
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof InventoryItem other)) {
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
        return "InventoryItem{productId='" + productId + "', onHand=" + quantityOnHand
                + ", reserved=" + quantityReserved + "}";
    }
}
