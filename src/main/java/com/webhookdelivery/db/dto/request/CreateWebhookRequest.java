package com.webhookdelivery.db.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.URL;

import java.util.List;

public record CreateWebhookRequest(
        @NotBlank
        @Pattern(regexp = "^[A-Z0-9_-]{3,64}$",
                message = "must be 3-64 characters: uppercase letters, digits, '-' or '_'")
        String code,
        @NotBlank @URL(regexp = "^https?://.*", message = "must be a valid http(s) URL") String url,
        @NotEmpty List<@NotBlank String> eventTypes
) {
}
