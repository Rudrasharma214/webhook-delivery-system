package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.request.CreateWebhookRequest;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.db.entity.WebhookConfig;
import com.webhookdelivery.db.repository.WebhookConfigRepository;
import com.webhookdelivery.util.ApiKeyGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class WebhookConfigService {

    private final WebhookConfigRepository webhookConfigRepository;
    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;
    private final Duration cacheTtl;

    public WebhookConfigService(WebhookConfigRepository webhookConfigRepository,
                                StringRedisTemplate redisTemplate,
                                JsonMapper jsonMapper,
                                @Value("${webhook.cache.ttl-ms}") long cacheTtlMs) {
        this.webhookConfigRepository = webhookConfigRepository;
        this.redisTemplate = redisTemplate;
        this.jsonMapper = jsonMapper;
        this.cacheTtl = Duration.ofMillis(cacheTtlMs);
    }

    public WebhookResponse create(UUID tenantId, CreateWebhookRequest request) {
        String[] eventTypes = request.eventTypes().stream().distinct().toArray(String[]::new);
        WebhookConfig config = webhookConfigRepository.save(
                new WebhookConfig(tenantId, request.url(), eventTypes, ApiKeyGenerator.newWebhookSecret()));
        evictCache(tenantId);
        return toResponse(config);
    }

    /** Active webhooks of the tenant subscribed to eventType. Read-through Redis cache; empty results are cached too. */
    public List<WebhookResponse> findActive(UUID tenantId, String eventType) {
        String key = cachePrefix(tenantId) + eventType;
        String cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            return List.of(jsonMapper.readValue(cached, WebhookResponse[].class));
        }

        List<WebhookResponse> webhooks = webhookConfigRepository.findByTenantIdAndActiveTrue(tenantId).stream()
                .filter(config -> Arrays.asList(config.getEventTypes()).contains(eventType))
                .map(this::toResponse)
                .toList();
        redisTemplate.opsForValue().set(key, jsonMapper.writeValueAsString(webhooks), cacheTtl);
        return webhooks;
    }

    /** Uncached: retries must see the current URL, secret and active flag. */
    public Optional<WebhookResponse> findActiveById(UUID webhookConfigId) {
        return webhookConfigRepository.findById(webhookConfigId)
                .filter(WebhookConfig::isActive)
                .map(this::toResponse);
    }

    /** Called after the config change has committed; deletes tenant:{tenantId}:webhooks:*. */
    private void evictCache(UUID tenantId) {
        ScanOptions options = ScanOptions.scanOptions().match(cachePrefix(tenantId) + "*").build();
        try (Cursor<String> keys = redisTemplate.scan(options)) {
            keys.forEachRemaining(redisTemplate::delete);
        }
    }

    private static String cachePrefix(UUID tenantId) {
        return "tenant:" + tenantId + ":webhooks:";
    }

    private WebhookResponse toResponse(WebhookConfig config) {
        return new WebhookResponse(config.getId(), config.getUrl(), List.of(config.getEventTypes()),
                config.getSecret(), config.isActive(), config.getCreatedAt());
    }
}
