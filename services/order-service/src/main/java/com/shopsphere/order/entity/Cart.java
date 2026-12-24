package com.shopsphere.order.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** A user's shopping cart: one per user, every line in the same currency. */
@Entity
@Table(name = "carts")
@Getter
@NoArgsConstructor
public class Cart {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true, length = 64, updatable = false)
    private String userId;

    @Column(name = "currency", length = 3)
    private String currency;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<CartItem> items = new ArrayList<>();

    public Cart(String userId) {
        this.userId = userId;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public Optional<CartItem> findItem(String productId) {
        return items.stream().filter(item -> item.getProductId().equals(productId)).findFirst();
    }

    /** Adds the product or replaces its quantity, refreshing the product snapshot. */
    public void putItem(String productId, String sku, String productName, BigDecimal unitPrice,
                        String itemCurrency, int quantity) {
        findItem(productId).ifPresentOrElse(
                item -> item.update(sku, productName, unitPrice, quantity),
                () -> items.add(new CartItem(this, productId, sku, productName, unitPrice, quantity)));
        this.currency = itemCurrency;
        touch();
    }

    public boolean removeItem(String productId) {
        boolean removed = items.removeIf(item -> item.getProductId().equals(productId));
        if (removed) {
            if (items.isEmpty()) {
                currency = null;
            }
            touch();
        }
        return removed;
    }

    public void clear() {
        items.clear();
        currency = null;
        touch();
    }

    private void touch() {
        updatedAt = Instant.now();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Cart other)) {
            return false;
        }
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
