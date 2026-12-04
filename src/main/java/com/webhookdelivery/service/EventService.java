package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.request.IngestEventRequest;
import com.webhookdelivery.db.dto.response.EventResponse;
import com.webhookdelivery.db.entity.Event;
import com.webhookdelivery.db.entity.OutboxEvent;
import com.webhookdelivery.db.repository.EventRepository;
import com.webhookdelivery.db.repository.OutboxEventRepository;
import com.webhookdelivery.kafka.message.EventMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

@Service
public class EventService {

    private final EventRepository eventRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final TransactionTemplate transactionTemplate;
    private final JsonMapper jsonMapper;
    private final String eventsTopic;

    public EventService(EventRepository eventRepository,
                        OutboxEventRepository outboxEventRepository,
                        TransactionTemplate transactionTemplate,
                        JsonMapper jsonMapper,
                        @Value("${webhook.kafka.topics.events}") String eventsTopic) {
        this.eventRepository = eventRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.transactionTemplate = transactionTemplate;
        this.jsonMapper = jsonMapper;
        this.eventsTopic = eventsTopic;
    }

    /** Same (tenant, Idempotency-Key) always returns the originally created event. */
    public EventResponse ingest(UUID tenantId, String idempotencyKey, IngestEventRequest request) {
        if (idempotencyKey == null) {
            return toResponse(save(tenantId, null, request));
        }

        Optional<Event> existing = eventRepository.findByTenantIdAndIdempotencyKey(tenantId, idempotencyKey);
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }

        try {
            return toResponse(save(tenantId, idempotencyKey, request));
        } catch (DataIntegrityViolationException e) {
            // A concurrent request with the same key committed first: return its event.
            return eventRepository.findByTenantIdAndIdempotencyKey(tenantId, idempotencyKey)
                    .map(this::toResponse)
                    .orElseThrow(() -> e);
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
