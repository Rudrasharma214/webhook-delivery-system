package com.webhookdelivery.db.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/** Body of POST /events. */
public record IngestEventRequest(
        // Decides which webhooks receive the event.
        @NotBlank
        @Size(max = 255)
        String eventType,
        // Any JSON object; delivered to the receiver unchanged.
        JsonNode payload
) {

    // A check on the whole record, so a missing or non-object payload fails validation.
    @AssertTrue(message = "payload must be a JSON object")
    public boolean isPayloadObject() {
        return payload != null && payload.isObject();
    }
}
