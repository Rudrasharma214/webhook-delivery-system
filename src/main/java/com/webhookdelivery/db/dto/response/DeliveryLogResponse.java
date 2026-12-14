package com.webhookdelivery.db.dto.response;

import com.webhookdelivery.db.enums.DeliveryStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One delivery attempt, as returned by GET /events/{eventId}/logs. */
public record DeliveryLogResponse(
        // Also sent to the receiver as X-Webhook-Delivery-Id.
        UUID id,
        UUID webhookConfigId,
        // 1 is the first delivery; higher numbers are retries.
        int attemptNumber,
        DeliveryStatus status,
        // HTTP status from the receiver; null when no response arrived.
        Integer responseCode,
        // Why the attempt failed; null on success.
        String errorMessage,
        // Set only when a retry is scheduled.
        OffsetDateTime nextRetryAt,
        // Set only on success.
        OffsetDateTime deliveredAt,
        OffsetDateTime createdAt
) {
}
