package com.webhookdelivery.db.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

public record TenantInfoResponse(UUID id, String name, String code, OffsetDateTime createdAt) {
}
