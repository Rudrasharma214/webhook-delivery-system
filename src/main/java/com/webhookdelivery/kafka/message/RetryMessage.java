package com.webhookdelivery.kafka.message;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Value of each record on the webhook.retry.* topics (key = tenantId).
 * attemptNumber is the attempt to perform next; event is the original webhook.events JSON.
 * It deliberately holds no URL, secret, signature or timestamp: the webhook config is re-read
 * and any signature is computed fresh on every attempt.
 */
public record RetryMessage(UUID webhookConfigId, int attemptNumber, OffsetDateTime nextRetryAt, String event) {
}
