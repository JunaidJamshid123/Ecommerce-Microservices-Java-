package com.shopsphere.inventory.exception;

import com.shopsphere.inventory.dto.response.StockShortage;

import java.util.List;

/** Thrown when a reservation can't be met; mapped to 409 with the list of shortages. */
public class InsufficientStockException extends RuntimeException {

    private final List<StockShortage> shortages;

    public InsufficientStockException(List<StockShortage> shortages) {
        super("Insufficient stock for " + shortages.size() + " product(s).");
        this.shortages = List.copyOf(shortages);
    }

    public List<StockShortage> getShortages() {
        return shortages;
    }
}
