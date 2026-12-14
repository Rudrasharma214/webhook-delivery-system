package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.response.DeliveryLogResponse;
import com.webhookdelivery.db.entity.DeliveryLog;
import com.webhookdelivery.db.repository.DeliveryLogRepository;
import com.webhookdelivery.db.repository.EventRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class LogService {

    private final EventRepository eventRepository;
    private final DeliveryLogRepository deliveryLogRepository;

    public LogService(EventRepository eventRepository, DeliveryLogRepository deliveryLogRepository) {
        this.eventRepository = eventRepository;
        this.deliveryLogRepository = deliveryLogRepository;
    }

    /** Empty if the event does not exist or belongs to another tenant. */
    public Optional<List<DeliveryLogResponse>> findByEvent(UUID tenantId, UUID eventId) {
        return eventRepository
                .findById(eventId)
                .filter(event -> event.getTenantId().equals(tenantId))
                .map(event ->
                        deliveryLogRepository.findByEventIdOrderByWebhookConfigIdAscAttemptNumberAsc(eventId).stream()
                                .map(this::toResponse)
                                .toList());
    }

    private DeliveryLogResponse toResponse(DeliveryLog entry) {
        return new DeliveryLogResponse(
                entry.getId(),
                entry.getWebhookConfigId(),
                entry.getAttemptNumber(),
                entry.getStatus(),
                entry.getResponseCode(),
                entry.getErrorMessage(),
                entry.getNextRetryAt(),
                entry.getDeliveredAt(),
                entry.getCreatedAt());
    }
}
