package com.webhookdelivery.db.dto.response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** secret is the HMAC signing key the receiver uses to verify X-Webhook-Signature. */
public record WebhookResponse(
        UUID id,
        String code,
        String url,
        List<String> eventTypes,
        String secret,
        boolean active,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
