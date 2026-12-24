package com.shopsphere.inventory.enums;

/** Kinds of stock change recorded in the movement history. */
public enum MovementType {
    INITIAL,
    RESTOCK,
    ADJUSTMENT,
    RESERVED,
    RELEASED,
    SOLD,
    RETURNED
}
