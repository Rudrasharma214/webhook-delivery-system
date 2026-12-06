package com.webhookdelivery.service;

import com.webhookdelivery.client.WebhookHttpClient;
import com.webhookdelivery.client.WebhookHttpResponse;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.db.entity.DeliveryLog;
import com.webhookdelivery.db.enums.DeliveryStatus;
import com.webhookdelivery.db.enums.EventStatus;
import com.webhookdelivery.db.repository.DeliveryLogRepository;
import com.webhookdelivery.db.repository.EventRepository;
import com.webhookdelivery.kafka.message.EventMessage;
import com.webhookdelivery.kafka.message.RetryMessage;
import com.webhookdelivery.kafka.producer.EventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Performs one delivery attempt. Deliberately not @Transactional: the HTTP call must never run
 * inside an open DB transaction, so each repository call below is its own short transaction.
 */
@Service
public class DeliveryService {

    private static final int FIRST_ATTEMPT = 1;
    private static final int MAX_ERROR_LENGTH = 500;

    private final WebhookHttpClient webhookHttpClient;
    private final DeliveryLogRepository deliveryLogRepository;
    private final EventRepository eventRepository;
    private final EventPublisher eventPublisher;
    private final JsonMapper jsonMapper;
    private final String retryTopic;

    public DeliveryService(WebhookHttpClient webhookHttpClient,
                           DeliveryLogRepository deliveryLogRepository,
                           EventRepository eventRepository,
                           EventPublisher eventPublisher,
                           JsonMapper jsonMapper,
                           @Value("${webhook.kafka.topics.retry-1m}") String retryTopic) {
        this.webhookHttpClient = webhookHttpClient;
        this.deliveryLogRepository = deliveryLogRepository;
        this.eventRepository = eventRepository;
        this.eventPublisher = eventPublisher;
        this.jsonMapper = jsonMapper;
        this.retryTopic = retryTopic;
    }

    /** POSTs body to the webhook and logs the attempt; a failed attempt is routed to the first retry topic. */
    public void deliver(EventMessage event, String body, WebhookResponse webhook) {
        UUID deliveryId = UUID.randomUUID();

        WebhookHttpResponse response;
        try {
            response = webhookHttpClient.post(webhook.url(), deliveryId, body);
        } catch (IOException e) {
            recordFailure(deliveryId, event, webhook, null, e.toString());
            return;
        }

        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            recordSuccess(deliveryId, event, webhook, response.statusCode());
            return;
        }
        recordFailure(deliveryId, event, webhook, response.statusCode(),
                "HTTP " + response.statusCode() + ": " + truncate(response.body()));
    }

    private void recordSuccess(UUID deliveryId, EventMessage event, WebhookResponse webhook, int statusCode) {
        deliveryLogRepository.save(new DeliveryLog(deliveryId, event.eventId(), webhook.id(), FIRST_ATTEMPT,
                DeliveryStatus.SUCCESS, statusCode, null, null, OffsetDateTime.now()));
        eventRepository.updateStatus(event.eventId(), EventStatus.DELIVERED);
    }

    private void recordFailure(UUID deliveryId, EventMessage event, WebhookResponse webhook,
                               Integer statusCode, String errorMessage) {
        deliveryLogRepository.save(new DeliveryLog(deliveryId, event.eventId(), webhook.id(), FIRST_ATTEMPT,
                DeliveryStatus.FAILED, statusCode, errorMessage, null, null));
        RetryMessage retry = new RetryMessage(event.eventId(), webhook.id(), FIRST_ATTEMPT);
        eventPublisher.publish(retryTopic, event.tenantId().toString(), jsonMapper.writeValueAsString(retry));
    }

    private static String truncate(String text) {
        return text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH);
    }
}
