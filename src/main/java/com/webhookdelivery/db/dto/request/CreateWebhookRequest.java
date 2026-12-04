package com.webhookdelivery.db.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.hibernate.validator.constraints.URL;

import java.util.List;

public record CreateWebhookRequest(
        @NotBlank @URL(regexp = "^https?://.*", message = "must be a valid http(s) URL") String url,
        @NotEmpty List<@NotBlank String> eventTypes
) {
}
