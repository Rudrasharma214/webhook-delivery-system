package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.request.CreateWebhookRequest;
import com.webhookdelivery.db.dto.request.UpdateWebhookRequest;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.db.dto.response.WebhookSummaryResponse;
import com.webhookdelivery.db.entity.WebhookConfig;
import com.webhookdelivery.db.repository.WebhookConfigRepository;
import com.webhookdelivery.util.ApiKeyGenerator;
import com.webhookdelivery.util.SecretCipher;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class WebhookConfigService {

    private final WebhookConfigRepository webhookConfigRepository;
    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;
    private final Duration cacheTtl;
    private final SecretCipher secretCipher;

    public WebhookConfigService(
            WebhookConfigRepository webhookConfigRepository,
            StringRedisTemplate redisTemplate,
            JsonMapper jsonMapper,
            @Value("${webhook.cache.ttl-ms}") long cacheTtlMs,
            SecretCipher secretCipher) {
        this.webhookConfigRepository = webhookConfigRepository;
        this.redisTemplate = redisTemplate;
        this.jsonMapper = jsonMapper;
        this.cacheTtl = Duration.ofMillis(cacheTtlMs);
        this.secretCipher = secretCipher;
    }

    /** Empty if the tenant already uses this code; a unique index enforces it, even under concurrency. */
    public Optional<WebhookResponse> create(UUID tenantId, CreateWebhookRequest request) {
        WebhookConfig config;
        try {
            config = webhookConfigRepository.save(new WebhookConfig(
                    tenantId,
                    request.code(),
                    request.url(),
                    distinct(request.eventTypes()),
                    ApiKeyGenerator.newWebhookSecret()));
        } catch (DataIntegrityViolationException e) {
            return Optional.empty();
        }
        evictCache(tenantId);
        return Optional.of(toResponse(config));
    }

    public List<WebhookSummaryResponse> list(UUID tenantId) {
        return webhookConfigRepository.findByTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(tenantId).stream()
                .map(this::toSummary)
                .toList();
    }

    /** Empty if the webhook does not exist, is deleted, or belongs to another tenant. */
    public Optional<WebhookSummaryResponse> get(UUID tenantId, String code) {
        return webhookConfigRepository
                .findByTenantIdAndCodeAndDeletedAtIsNull(tenantId, code)
                .map(this::toSummary);
    }

    public Optional<WebhookSummaryResponse> update(UUID tenantId, String code, UpdateWebhookRequest request) {
        return webhookConfigRepository
                .findByTenantIdAndCodeAndDeletedAtIsNull(tenantId, code)
                .map(config -> {
                    config.update(request.url(), distinct(request.eventTypes()), request.active());
                    WebhookConfig saved = webhookConfigRepository.save(config);
                    evictCache(tenantId);
                    return toSummary(saved);
                });
    }

    /** Soft delete (delivery logs keep referencing the config). False if there was nothing to delete. */
    public boolean delete(UUID tenantId, String code) {
        return webhookConfigRepository
                .findByTenantIdAndCodeAndDeletedAtIsNull(tenantId, code)
                .map(config -> {
                    config.markDeleted();
                    webhookConfigRepository.save(config);
                    evictCache(tenantId);
                    return true;
                })
                .orElse(false);
    }

    /** Active webhooks subscribed to eventType, read through the Redis cache (empty results cached too). */
    public List<WebhookResponse> findActive(UUID tenantId, String eventType) {
        String key = cachePrefix(tenantId) + eventType;
        String cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            return List.of(jsonMapper.readValue(secretCipher.decrypt(cached), WebhookResponse[].class));
        }

        List<WebhookResponse> webhooks =
                webhookConfigRepository.findByTenantIdAndActiveTrueAndDeletedAtIsNull(tenantId).stream()
                        .filter(config -> Arrays.asList(config.getEventTypes()).contains(eventType))
                        .map(this::toResponse)
                        .toList();
        // The cached list holds signing secrets, so it is encrypted like the database column.
        redisTemplate.opsForValue().set(key, secretCipher.encrypt(jsonMapper.writeValueAsString(webhooks)), cacheTtl);
        return webhooks;
    }

    /** Uncached: retries must see the current URL, secret and active flag. */
    public Optional<WebhookResponse> findActiveById(UUID webhookConfigId) {
        return webhookConfigRepository
                .findById(webhookConfigId)
                .filter(config -> config.isActive() && !config.isDeleted())
                .map(this::toResponse);
    }

    /** Called after the config change has committed; deletes tenant:{tenantId}:webhooks:*. */
    private void evictCache(UUID tenantId) {
        ScanOptions options =
                ScanOptions.scanOptions().match(cachePrefix(tenantId) + "*").build();
        try (Cursor<String> keys = redisTemplate.scan(options)) {
            keys.forEachRemaining(redisTemplate::delete);
        }
    }

    private static String cachePrefix(UUID tenantId) {
        return "tenant:" + tenantId + ":webhooks:";
    }

    private static String[] distinct(List<String> eventTypes) {
        return eventTypes.stream().distinct().toArray(String[]::new);
    }

    private WebhookSummaryResponse toSummary(WebhookConfig config) {
        return new WebhookSummaryResponse(
                config.getId(),
                config.getCode(),
                config.getUrl(),
                List.of(config.getEventTypes()),
                config.isActive(),
                config.getCreatedAt(),
                config.getUpdatedAt());
    }

    private WebhookResponse toResponse(WebhookConfig config) {
        return new WebhookResponse(
                config.getId(),
                config.getCode(),
                config.getUrl(),
                List.of(config.getEventTypes()),
                config.getSecret(),
                config.isActive(),
                config.getCreatedAt(),
                config.getUpdatedAt());
    }
}
