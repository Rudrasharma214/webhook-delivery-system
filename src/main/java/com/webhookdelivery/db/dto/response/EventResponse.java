package com.webhookdelivery.db.dto.response;

import com.webhookdelivery.db.enums.EventStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

public record EventResponse(UUID id, String eventType, EventStatus status, OffsetDateTime createdAt) {
}
