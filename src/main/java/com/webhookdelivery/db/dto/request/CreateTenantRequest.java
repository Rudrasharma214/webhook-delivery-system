package com.webhookdelivery.db.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateTenantRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank
        @Pattern(regexp = "^[A-Z0-9_-]{3,64}$",
                message = "must be 3-64 characters: uppercase letters, digits, '-' or '_'")
        String code
) {
}
