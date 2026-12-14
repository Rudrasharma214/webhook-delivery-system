package com.webhookdelivery.web.controller;

import com.webhookdelivery.db.dto.request.CreateWebhookRequest;
import com.webhookdelivery.db.dto.request.UpdateWebhookRequest;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.db.dto.response.WebhookSummaryResponse;
import com.webhookdelivery.service.WebhookConfigService;
import com.webhookdelivery.web.filter.ApiKeyAuthFilter;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The tenant is identified by the X-Tenant-ID header (checked by ApiKeyAuthFilter); a webhook is
 * identified by its caller-chosen code in the path. A webhook of another tenant is reported as 404.
 */
@RestController
@RequestMapping("/webhooks")
public class WebhookController {

    private final WebhookConfigService webhookConfigService;

    public WebhookController(WebhookConfigService webhookConfigService) {
        this.webhookConfigService = webhookConfigService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WebhookResponse create(
            @RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId,
            @Valid @RequestBody CreateWebhookRequest request) {
        return webhookConfigService
                .create(tenantId, request)
                .orElseThrow(() -> new ErrorResponseException(
                        HttpStatus.CONFLICT,
                        ProblemDetail.forStatusAndDetail(
                                HttpStatus.CONFLICT,
                                "Webhook code '" + request.code() + "' is already used by this tenant"),
                        null));
    }

    @GetMapping
    public List<WebhookSummaryResponse> list(@RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId) {
        return webhookConfigService.list(tenantId);
    }

    @GetMapping("/{webhookCode}")
    public WebhookSummaryResponse get(
            @RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId, @PathVariable String webhookCode) {
        return webhookConfigService.get(tenantId, webhookCode).orElseThrow(() -> notFound(webhookCode));
    }

    @PutMapping("/{webhookCode}")
    public WebhookSummaryResponse update(
            @RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId,
            @PathVariable String webhookCode,
            @Valid @RequestBody UpdateWebhookRequest request) {
        return webhookConfigService.update(tenantId, webhookCode, request).orElseThrow(() -> notFound(webhookCode));
    }

    @DeleteMapping("/{webhookCode}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId, @PathVariable String webhookCode) {
        if (!webhookConfigService.delete(tenantId, webhookCode)) {
            throw notFound(webhookCode);
        }
    }

    private static ResponseStatusException notFound(String webhookCode) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Webhook '" + webhookCode + "' not found");
    }
}
