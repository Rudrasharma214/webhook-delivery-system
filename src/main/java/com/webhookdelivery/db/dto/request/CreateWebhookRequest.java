package com.webhookdelivery.db.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.hibernate.validator.constraints.URL;

/** Body of POST /webhooks. */
public record CreateWebhookRequest(
        // Chosen by the tenant; unique among its own webhooks and used in the URL path.
        @NotBlank
        @Pattern(
                regexp = "^[A-Z0-9_-]{3,64}$",
                message = "must be 3-64 characters: uppercase letters, digits, '-' or '_'")
        String code,
        // Endpoint that receives the deliveries.
        @NotBlank @URL(regexp = "^https?://.*", message = "must be a valid http(s) URL") @PublicUrl
        String url,
        // Event types to subscribe to; duplicates are removed.
        @NotEmpty List<@NotBlank String> eventTypes) {}
