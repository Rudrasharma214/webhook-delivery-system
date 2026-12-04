package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.request.CreateWebhookRequest;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.db.entity.WebhookConfig;
import com.webhookdelivery.db.repository.WebhookConfigRepository;
import com.webhookdelivery.util.ApiKeyGenerator;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class WebhookConfigService {

    private final WebhookConfigRepository webhookConfigRepository;

    public WebhookConfigService(WebhookConfigRepository webhookConfigRepository) {
        this.webhookConfigRepository = webhookConfigRepository;
    }

    public WebhookResponse create(UUID tenantId, CreateWebhookRequest request) {
        String[] eventTypes = request.eventTypes().stream().distinct().toArray(String[]::new);
        WebhookConfig config = webhookConfigRepository.save(
                new WebhookConfig(tenantId, request.url(), eventTypes, ApiKeyGenerator.newWebhookSecret()));
        return new WebhookResponse(config.getId(), config.getUrl(), List.of(config.getEventTypes()),
                config.getSecret(), config.isActive(), config.getCreatedAt());
    }
}
