package com.webhookdelivery.db.dto.response;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** A webhook as read back later: the signing secret is only returned by WebhookResponse at creation. */
public record WebhookSummaryResponse(
        UUID id,
        String code,
        String url,
        List<String> eventTypes,
        boolean active,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
