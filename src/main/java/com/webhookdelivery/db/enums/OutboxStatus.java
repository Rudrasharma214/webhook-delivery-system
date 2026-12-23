package com.webhookdelivery.db.enums;

/** Whether an outbox row has reached Kafka. */
public enum OutboxStatus {
    // Waiting for the poller.
    NEW,
    // Accepted by Kafka.
    PUBLISHED,
    // Too large for Kafka, set aside so it does not block the rows behind it.
    FAILED
}
