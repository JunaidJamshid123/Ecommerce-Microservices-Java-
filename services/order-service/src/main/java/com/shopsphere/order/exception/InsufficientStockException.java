package com.shopsphere.order.exception;

import com.shopsphere.order.dto.response.StockShortage;

import java.util.List;

/** Thrown when inventory-service cannot reserve the cart; mapped to 409 with the list of shortages. */
public class InsufficientStockException extends RuntimeException {

    private final List<StockShortage> shortages;

    public InsufficientStockException(List<StockShortage> shortages) {
        super("Not enough stock for " + shortages.size() + " product(s) in your cart.");
        this.shortages = List.copyOf(shortages);
    }

    public List<StockShortage> getShortages() {
        return shortages;
    }
}
