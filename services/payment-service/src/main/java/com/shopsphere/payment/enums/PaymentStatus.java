package com.shopsphere.payment.enums;

/** Payment lifecycle: PROCESSING → SUCCEEDED (→ REFUNDED) or FAILED. */
public enum PaymentStatus {
    PROCESSING, SUCCEEDED, FAILED, REFUNDED
}
