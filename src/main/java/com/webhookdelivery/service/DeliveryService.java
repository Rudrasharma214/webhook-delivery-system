package com.webhookdelivery.service;

import com.webhookdelivery.client.WebhookHttpClient;
import com.webhookdelivery.client.WebhookHttpResponse;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.db.entity.DeliveryLog;
import com.webhookdelivery.db.enums.DeliveryStatus;
import com.webhookdelivery.db.repository.DeliveryLogRepository;
import com.webhookdelivery.db.repository.EventRepository;
import com.webhookdelivery.kafka.message.DlqMessage;
import com.webhookdelivery.kafka.message.EventMessage;
import com.webhookdelivery.kafka.message.RetryMessage;
import com.webhookdelivery.kafka.producer.EventPublisher;
import com.webhookdelivery.util.EventStatusRollup;
import com.webhookdelivery.util.RetryTiers;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Performs delivery attempts. Deliberately not @Transactional: the HTTP call must never run
 * inside an open DB transaction, so each repository call below is its own short transaction.
 */
@Service
public class DeliveryService {

    public static final int FIRST_ATTEMPT = 1;
    private static final int MAX_ERROR_LENGTH = 500;
    private static final Logger log = LoggerFactory.getLogger(DeliveryService.class);

    private final WebhookHttpClient webhookHttpClient;
    private final DeliveryLogRepository deliveryLogRepository;
    private final EventRepository eventRepository;
    private final EventPublisher eventPublisher;
    private final JsonMapper jsonMapper;
    private final List<RetryTiers.Tier> retryTiers;
    private final String dlqTopic;

    public DeliveryService(
            WebhookHttpClient webhookHttpClient,
            DeliveryLogRepository deliveryLogRepository,
            EventRepository eventRepository,
            EventPublisher eventPublisher,
            JsonMapper jsonMapper,
            List<RetryTiers.Tier> retryTiers,
            @Value("${webhook.kafka.topics.dlq}") String dlqTopic) {
        this.webhookHttpClient = webhookHttpClient;
        this.deliveryLogRepository = deliveryLogRepository;
        this.eventRepository = eventRepository;
        this.eventPublisher = eventPublisher;
        this.jsonMapper = jsonMapper;
        this.retryTiers = retryTiers;
        this.dlqTopic = dlqTopic;
    }

    /** One attempt: skipped if already SUCCESS; a failure is logged and routed to the next retry tier or the DLQ. */
    public void deliver(EventMessage event, String body, WebhookResponse webhook, int attempt) {
        if (deliveryLogRepository.existsByEventIdAndWebhookConfigIdAndStatus(
                event.eventId(), webhook.id(), DeliveryStatus.SUCCESS)) {
            log.info("Skipping event {} for webhook {}: already delivered", event.eventId(), webhook.id());
            return;
        }

        UUID deliveryId = UUID.randomUUID();
        WebhookHttpResponse response;
        try {
            response = webhookHttpClient.post(webhook.url(), webhook.secret(), deliveryId, body);
        } catch (IOException e) {
            recordFailure(deliveryId, event, body, webhook, attempt, null, e.toString());
            return;
        }

        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            deliveryLogRepository.save(new DeliveryLog(
                    deliveryId,
                    event.eventId(),
                    webhook.id(),
                    attempt,
                    DeliveryStatus.SUCCESS,
                    response.statusCode(),
                    null,
                    null,
                    OffsetDateTime.now()));
            return;
        }
        recordFailure(
                deliveryId,
                event,
                body,
                webhook,
                attempt,
                response.statusCode(),
                "HTTP " + response.statusCode() + ": " + truncate(response.body()));
    }

    /** Ends the retry chain for a webhook that can no longer be delivered to (e.g. deactivated). */
    public void abandon(EventMessage event, UUID webhookConfigId, int attempt, String reason) {
        sendToDlq(UUID.randomUUID(), event, webhookConfigId, attempt, null, reason);
    }

    /**
     * Rolls each webhook's latest attempt up into the event status. The event stays PENDING
     * until every webhook has reached a terminal state (SUCCESS or DLQ).
     */
    public void refreshEventStatus(UUID eventId) {
        Map<UUID, DeliveryStatus> latestByWebhook = new HashMap<>();
        for (DeliveryLog entry :
                deliveryLogRepository.findByEventIdOrderByWebhookConfigIdAscAttemptNumberAsc(eventId)) {
            latestByWebhook.put(entry.getWebhookConfigId(), entry.getStatus());
        }
        EventStatusRollup.of(latestByWebhook.values())
                .ifPresent(status -> eventRepository.updateStatus(eventId, status));
    }

    private void recordFailure(
            UUID deliveryId,
            EventMessage event,
            String body,
            WebhookResponse webhook,
            int attempt,
            Integer statusCode,
            String errorMessage) {
        Optional<RetryTiers.Tier> tier = RetryTiers.forFailedAttempt(attempt, retryTiers);
        if (tier.isEmpty()) {
            sendToDlq(deliveryId, event, webhook.id(), attempt, statusCode, errorMessage);
            return;
        }

        OffsetDateTime nextRetryAt = OffsetDateTime.now().plus(tier.get().delay());
        deliveryLogRepository.save(new DeliveryLog(
                deliveryId,
                event.eventId(),
                webhook.id(),
                attempt,
                DeliveryStatus.RETRY_SCHEDULED,
                statusCode,
                errorMessage,
                nextRetryAt,
                null));
        publish(tier.get().topic(), event, new RetryMessage(webhook.id(), attempt + 1, nextRetryAt, body));
    }

    private void sendToDlq(
            UUID deliveryId,
            EventMessage event,
            UUID webhookConfigId,
            int attempt,
            Integer statusCode,
            String errorMessage) {
        deliveryLogRepository.save(new DeliveryLog(
                deliveryId,
                event.eventId(),
                webhookConfigId,
                attempt,
                DeliveryStatus.DLQ,
                statusCode,
                errorMessage,
                null,
                null));
        publish(
                dlqTopic,
                event,
                new DlqMessage(event.eventId(), event.tenantId(), webhookConfigId, attempt, errorMessage));
    }

    private void publish(String topic, EventMessage event, Object message) {
        eventPublisher.publish(topic, event.tenantId().toString(), jsonMapper.writeValueAsString(message));
    }

    private static String truncate(String text) {
        return text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH);
    }
}
