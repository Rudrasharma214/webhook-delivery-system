package com.webhookdelivery.db.dto.response;

import com.webhookdelivery.db.enums.EventStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

/** An accepted event, as returned by POST /events. */
public record EventResponse(
        // Used to look up the delivery logs.
        UUID id,
        String eventType,
        // PENDING until every webhook has succeeded or reached the DLQ.
        EventStatus status,
        OffsetDateTime createdAt
) {
}
