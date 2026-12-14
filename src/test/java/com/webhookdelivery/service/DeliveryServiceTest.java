package com.webhookdelivery.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.webhookdelivery.client.WebhookHttpClient;
import com.webhookdelivery.client.WebhookHttpResponse;
import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.db.entity.DeliveryLog;
import com.webhookdelivery.db.enums.DeliveryStatus;
import com.webhookdelivery.db.enums.EventStatus;
import com.webhookdelivery.db.repository.DeliveryLogRepository;
import com.webhookdelivery.db.repository.EventRepository;
import com.webhookdelivery.kafka.message.EventMessage;
import com.webhookdelivery.kafka.producer.EventPublisher;
import com.webhookdelivery.util.RetryTiers;
import java.io.IOException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class DeliveryServiceTest {

    private static final String BODY = "{}";

    @Mock
    WebhookHttpClient httpClient;

    @Mock
    DeliveryLogRepository deliveryLogRepository;

    @Mock
    EventRepository eventRepository;

    @Mock
    EventPublisher eventPublisher;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final UUID tenantId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();
    private final WebhookResponse webhook = new WebhookResponse(
            UUID.randomUUID(),
            "PAYMENTS",
            "https://example.test/hook",
            List.of("a.b"),
            "secret",
            true,
            OffsetDateTime.now(),
            OffsetDateTime.now());
    private EventMessage event;
    private DeliveryService service;

    @BeforeEach
    void setUp() {
        event = new EventMessage(eventId, tenantId, "a.b", jsonMapper.readTree("{}"));
        List<RetryTiers.Tier> tiers = List.of(
                new RetryTiers.Tier("retry.1m", Duration.ofMinutes(1)),
                new RetryTiers.Tier("retry.5m", Duration.ofMinutes(5)),
                new RetryTiers.Tier("retry.30m", Duration.ofMinutes(30)));
        service = new DeliveryService(
                httpClient, deliveryLogRepository, eventRepository, eventPublisher, jsonMapper, tiers, "dlq");
    }

    @Test
    void skipsDeliveryWhenEventAndWebhookAreAlreadySuccess() {
        when(deliveryLogRepository.existsByEventIdAndWebhookConfigIdAndStatus(
                        eventId, webhook.id(), DeliveryStatus.SUCCESS))
                .thenReturn(true);

        service.deliver(event, BODY, webhook, 2);

        verifyNoInteractions(httpClient, eventPublisher);
        verify(deliveryLogRepository, never()).save(any());
    }

    @Test
    void failureWithRetriesLeftLogsRetryScheduledAndPublishesToTheTier() throws IOException {
        when(httpClient.post(eq(webhook.url()), eq(webhook.secret()), any(UUID.class), eq(BODY)))
                .thenReturn(new WebhookHttpResponse(500, "boom"));

        service.deliver(event, BODY, webhook, 2);

        DeliveryLog logged = savedLog();
        assertThat(logged.getStatus()).isEqualTo(DeliveryStatus.RETRY_SCHEDULED);
        assertThat(logged.getAttemptNumber()).isEqualTo(2);
        assertThat(logged.getResponseCode()).isEqualTo(500);
        assertThat(logged.getNextRetryAt()).isAfter(OffsetDateTime.now().plusMinutes(4));
        verify(eventPublisher).publish(eq("retry.5m"), eq(tenantId.toString()), anyString());
    }

    @Test
    void failureOnTheLastAttemptLogsDlqAndPublishesToTheDlq() throws IOException {
        when(httpClient.post(eq(webhook.url()), eq(webhook.secret()), any(UUID.class), eq(BODY)))
                .thenThrow(new IOException("timeout"));

        service.deliver(event, BODY, webhook, 4);

        DeliveryLog logged = savedLog();
        assertThat(logged.getStatus()).isEqualTo(DeliveryStatus.DLQ);
        assertThat(logged.getNextRetryAt()).isNull();
        verify(eventPublisher).publish(eq("dlq"), eq(tenantId.toString()), anyString());
    }

    @Test
    void refreshEventStatusUsesTheLatestAttemptPerWebhook() {
        UUID secondWebhookId = UUID.randomUUID();
        when(deliveryLogRepository.findByEventIdOrderByWebhookConfigIdAscAttemptNumberAsc(eventId))
                .thenReturn(List.of(
                        log(webhook.id(), 1, DeliveryStatus.RETRY_SCHEDULED),
                        log(webhook.id(), 2, DeliveryStatus.SUCCESS),
                        log(secondWebhookId, 4, DeliveryStatus.DLQ)));

        service.refreshEventStatus(eventId);

        verify(eventRepository).updateStatus(eventId, EventStatus.PARTIAL_FAILURE);
    }

    @Test
    void refreshEventStatusLeavesEventPendingWhileARetryIsScheduled() {
        when(deliveryLogRepository.findByEventIdOrderByWebhookConfigIdAscAttemptNumberAsc(eventId))
                .thenReturn(List.of(log(webhook.id(), 1, DeliveryStatus.RETRY_SCHEDULED)));

        service.refreshEventStatus(eventId);

        verifyNoInteractions(eventRepository);
    }

    private DeliveryLog savedLog() {
        ArgumentCaptor<DeliveryLog> captor = ArgumentCaptor.forClass(DeliveryLog.class);
        verify(deliveryLogRepository).save(captor.capture());
        return captor.getValue();
    }

    private DeliveryLog log(UUID webhookConfigId, int attempt, DeliveryStatus status) {
        return new DeliveryLog(UUID.randomUUID(), eventId, webhookConfigId, attempt, status, null, null, null, null);
    }
}
