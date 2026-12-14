package com.webhookdelivery.db.dto.response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Webhook including its secret: returned at creation and used internally for delivery. */
public record WebhookResponse(
        UUID id,
        String code,
        String url,
        List<String> eventTypes,
        // Signing key the receiver uses to verify X-Webhook-Signature.
        String secret,
        boolean active,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
