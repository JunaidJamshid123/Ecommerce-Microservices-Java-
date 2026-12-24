package com.shopsphere.inventory.dto.response;

/** A product that couldn't be reserved, with the requested and available units. */
public record StockShortage(String productId, int requested, int available) {
}
