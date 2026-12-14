package com.webhookdelivery.db.enums;

/** Overall result of an event across all its webhooks. */
public enum EventStatus {
    // At least one webhook has not finished yet.
    PENDING,
    // Every webhook succeeded.
    DELIVERED,
    // Some webhooks succeeded and others ended in the DLQ.
    PARTIAL_FAILURE,
    // Every webhook ended in the DLQ.
    FAILED
}
