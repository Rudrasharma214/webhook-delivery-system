package com.webhookdelivery.db.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

/** The tenant as returned by GET /tenants; never includes the API key. */
public record TenantInfoResponse(
        UUID id,
        String name,
        String code,
        OffsetDateTime createdAt
) {
}
