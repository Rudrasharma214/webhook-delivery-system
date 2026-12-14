package com.webhookdelivery.db.enums;

/** Whether an outbox row has reached Kafka. */
public enum OutboxStatus {
    // Waiting for the poller.
    NEW,
    // Accepted by Kafka.
    PUBLISHED
}
