package com.shopsphere.inventory.enums;

/** Reservation lifecycle: RESERVED, then CONFIRMED, RELEASED or EXPIRED; a CONFIRMED one can be RETURNED (refund). */
public enum ReservationStatus {
    RESERVED,
    CONFIRMED,
    RELEASED,
    EXPIRED,
    RETURNED
}
