package com.webhookdelivery.kafka.message;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A record on the webhook.retry.* topics (key = tenantId); attemptNumber is the attempt to run next.
 * It holds no URL or secret: the webhook config is re-read and the request re-signed on every attempt.
 */
public record RetryMessage(UUID webhookConfigId, int attemptNumber, OffsetDateTime nextRetryAt, String event) {}
