package com.webhookdelivery.web.controller;

import com.webhookdelivery.db.dto.request.CreateWebhookRequest;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.service.WebhookConfigService;
import com.webhookdelivery.web.filter.ApiKeyAuthFilter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/tenants/{tenantId}/webhooks")
public class WebhookController {

    private final WebhookConfigService webhookConfigService;

    public WebhookController(WebhookConfigService webhookConfigService) {
        this.webhookConfigService = webhookConfigService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WebhookResponse create(@PathVariable UUID tenantId,
                                  @RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID authenticatedTenantId,
                                  @Valid @RequestBody CreateWebhookRequest request) {
        if (!tenantId.equals(authenticatedTenantId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "API key does not belong to this tenant");
        }
        return webhookConfigService.create(tenantId, request);
    }
}
