package com.shopsphere.order.dto.response;

/** A product inventory-service could not reserve, with the requested and available units. */
public record StockShortage(String productId, int requested, int available) {
}
