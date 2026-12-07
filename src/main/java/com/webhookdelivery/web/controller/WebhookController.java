package com.webhookdelivery.web.controller;

import com.webhookdelivery.db.dto.request.CreateWebhookRequest;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.service.WebhookConfigService;
import com.webhookdelivery.web.filter.ApiKeyAuthFilter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The tenant is identified by the X-Tenant-ID header (checked by ApiKeyAuthFilter), not by the URL. */
@RestController
@RequestMapping("/webhooks")
public class WebhookController {

    private final WebhookConfigService webhookConfigService;

    public WebhookController(WebhookConfigService webhookConfigService) {
        this.webhookConfigService = webhookConfigService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WebhookResponse create(@RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId,
                                  @Valid @RequestBody CreateWebhookRequest request) {
        return webhookConfigService.create(tenantId, request);
    }
}
