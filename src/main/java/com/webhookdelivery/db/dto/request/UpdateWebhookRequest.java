package com.webhookdelivery.db.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.URL;

import java.util.List;

/** Full replacement of the editable fields; the signing secret never changes. */
public record UpdateWebhookRequest(
        // New endpoint URL.
        @NotBlank
        @URL(regexp = "^https?://.*", message = "must be a valid http(s) URL")
        String url,
        // Replaces the whole list of subscribed event types.
        @NotEmpty
        List<@NotBlank String> eventTypes,
        // false pauses deliveries without deleting the webhook.
        @NotNull
        Boolean active
) {
}
