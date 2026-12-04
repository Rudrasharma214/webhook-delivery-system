package com.webhookdelivery.db.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

public record IngestEventRequest(
        @NotBlank @Size(max = 255) String eventType,
        JsonNode payload
) {

    @AssertTrue(message = "payload must be a JSON object")
    public boolean isPayloadObject() {
        return payload != null && payload.isObject();
    }
}
