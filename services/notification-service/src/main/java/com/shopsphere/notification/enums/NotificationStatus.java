package com.shopsphere.notification.enums;

/** SENT: email delivered to the SMTP server; SKIPPED: nothing to send (no template or no address); FAILED: gave up after retries. */
public enum NotificationStatus {
    SENT, SKIPPED, FAILED
}
