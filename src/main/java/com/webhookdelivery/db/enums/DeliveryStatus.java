package com.webhookdelivery.db.enums;

/** Outcome of one delivery attempt, stored in delivery_logs. */
public enum DeliveryStatus {
    // The receiver answered 2xx.
    SUCCESS,
    // Allowed by the database, but not written today: a failure is RETRY_SCHEDULED or DLQ.
    FAILED,
    // The attempt failed and another one is queued.
    RETRY_SCHEDULED,
    // No more attempts: retries ran out, or the webhook was deleted or deactivated.
    DLQ
}
