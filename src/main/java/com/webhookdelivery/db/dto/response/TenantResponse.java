package com.webhookdelivery.db.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Returned on creation and key rotation, the only times apiKey is visible; only its hash is stored. */
public record TenantResponse(
        UUID id,
        String name,
        String code,
        // Plain API key, shown only in this response.
        String apiKey,
        OffsetDateTime createdAt
) {
}
