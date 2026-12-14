package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.request.IngestEventRequest;
import com.webhookdelivery.db.dto.response.EventResponse;
import com.webhookdelivery.db.entity.Event;
import com.webhookdelivery.db.entity.OutboxEvent;
import com.webhookdelivery.db.repository.EventRepository;
import com.webhookdelivery.db.repository.OutboxEventRepository;
import com.webhookdelivery.kafka.message.EventMessage;
import com.webhookdelivery.util.IdempotencyUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Service
public class EventService {

    private static final Logger log = LoggerFactory.getLogger(EventService.class);

    private final EventRepository eventRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final TransactionTemplate transactionTemplate;
    private final JsonMapper jsonMapper;
    private final String eventsTopic;
    private final StringRedisTemplate redisTemplate;
    private final Duration idempotencyTtl;

    public EventService(EventRepository eventRepository,
                        OutboxEventRepository outboxEventRepository,
                        TransactionTemplate transactionTemplate,
                        JsonMapper jsonMapper,
                        @Value("${webhook.kafka.topics.events}") String eventsTopic,
                        StringRedisTemplate redisTemplate,
                        @Value("${webhook.idempotency.ttl-ms}") long idempotencyTtlMs) {
        this.eventRepository = eventRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.transactionTemplate = transactionTemplate;
        this.jsonMapper = jsonMapper;
        this.eventsTopic = eventsTopic;
        this.redisTemplate = redisTemplate;
        this.idempotencyTtl = Duration.ofMillis(idempotencyTtlMs);
    }

    /**
     * Same (tenant, Idempotency-Key) always returns the originally created event. Redis is checked first;
     * the unique constraint in the database is what guarantees it, so a Redis miss or outage is harmless.
     */
    public EventResponse ingest(UUID tenantId, String idempotencyKey, IngestEventRequest request) {
        if (idempotencyKey == null) {
            return toResponse(save(tenantId, null, request));
        }

        String cacheKey = IdempotencyUtil.cacheKey(tenantId, idempotencyKey);
        Optional<Event> cached = cachedEventId(cacheKey).flatMap(eventRepository::findById);
        if (cached.isPresent()) {
            return toResponse(cached.get());
        }

        Event event = eventRepository.findByTenantIdAndIdempotencyKey(tenantId, idempotencyKey)
                .orElseGet(() -> saveOnce(tenantId, idempotencyKey, request));
        cacheEventId(cacheKey, event.getId());
        return toResponse(event);
    }

    private Event saveOnce(UUID tenantId, String idempotencyKey, IngestEventRequest request) {
        try {
            return save(tenantId, idempotencyKey, request);
        } catch (DataIntegrityViolationException e) {
            // A concurrent request with the same key committed first: return its event.
            return eventRepository.findByTenantIdAndIdempotencyKey(tenantId, idempotencyKey)
                    .orElseThrow(() -> e);
        }
    }

    private Optional<UUID> cachedEventId(String cacheKey) {
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(cacheKey)).map(UUID::fromString);
        } catch (DataAccessException e) {
            log.warn("Idempotency cache skipped, Redis unavailable: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private void cacheEventId(String cacheKey, UUID eventId) {
        try {
            redisTemplate.opsForValue().set(cacheKey, eventId.toString(), idempotencyTtl);
        } catch (DataAccessException e) {
            log.warn("Idempotency cache not written, Redis unavailable: {}", e.getMessage());
        }
    }

    /** Event and outbox row are written in one transaction (outbox pattern). */
    private Event save(UUID tenantId, String idempotencyKey, IngestEventRequest request) {
        return transactionTemplate.execute(status -> {
            Event event = eventRepository.save(
                    new Event(tenantId, request.eventType(), request.payload().toString(), idempotencyKey));
            EventMessage message = new EventMessage(event.getId(), tenantId, event.getEventType(), request.payload());
            outboxEventRepository.save(new OutboxEvent(
                    event.getId(), eventsTopic, tenantId.toString(), jsonMapper.writeValueAsString(message)));
            return event;
        });
    }

    private EventResponse toResponse(Event event) {
        return new EventResponse(event.getId(), event.getEventType(), event.getStatus(), event.getCreatedAt());
    }
}
