package com.webhookdelivery.kafka.message;

import java.util.UUID;

/** Value of each record on the webhook.retry.* topics (key = tenantId). */
public record RetryMessage(UUID eventId, UUID webhookConfigId, int attemptNumber) {
}
