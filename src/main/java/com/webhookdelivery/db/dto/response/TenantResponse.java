package com.webhookdelivery.db.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

/** apiKey is returned only once, at creation; only its hash is stored. */
public record TenantResponse(UUID id, String name, String code, String apiKey, OffsetDateTime createdAt) {
}
