package com.webhookdelivery.db.dto.response;

import com.webhookdelivery.db.enums.DeliveryStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

public record DeliveryLogResponse(
        UUID id,
        UUID webhookConfigId,
        int attemptNumber,
        DeliveryStatus status,
        Integer responseCode,
        String errorMessage,
        OffsetDateTime nextRetryAt,
        OffsetDateTime deliveredAt,
        OffsetDateTime createdAt
) {
}
