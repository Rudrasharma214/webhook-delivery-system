package com.webhookdelivery.kafka;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.kafka.consumer.EventDeliveryConsumer;
import com.webhookdelivery.service.DeliveryService;
import com.webhookdelivery.service.WebhookConfigService;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;
import tools.jackson.databind.json.JsonMapper;

class EventDeliveryConsumerTest {

    private final WebhookConfigService webhookConfigService = mock(WebhookConfigService.class);
    private final DeliveryService deliveryService = mock(DeliveryService.class);
    private final Acknowledgment acknowledgment = mock(Acknowledgment.class);
    private final EventDeliveryConsumer consumer =
            new EventDeliveryConsumer(JsonMapper.builder().build(), webhookConfigService, deliveryService, 2);

    private final UUID eventId = UUID.randomUUID();
    private final String message = """
            {"eventId":"%s","tenantId":"%s","eventType":"a.b","payload":{}}""".formatted(eventId, UUID.randomUUID());

    @AfterEach
    void stopThreads() {
        consumer.close();
    }

    @Test
    void webhooksOfOneEventAreCalledAtTheSameTime() {
        when(webhookConfigService.findActive(any(), anyString())).thenReturn(List.of(webhook(), webhook()));
        CountDownLatch bothStarted = new CountDownLatch(2);
        doAnswer(invocation -> {
                    bothStarted.countDown();
                    // Fails if the second call only starts after the first has returned.
                    assertTrue(bothStarted.await(5, TimeUnit.SECONDS));
                    return null;
                })
                .when(deliveryService)
                .deliver(any(), anyString(), any(), anyInt());

        consumer.onEvent(message, acknowledgment);

        verify(deliveryService).refreshEventStatus(eventId);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void offsetIsNotCommittedWhenADeliveryThrows() {
        when(webhookConfigService.findActive(any(), anyString())).thenReturn(List.of(webhook()));
        doThrow(new IllegalStateException("database down"))
                .when(deliveryService)
                .deliver(any(), anyString(), any(), anyInt());

        assertThrows(RuntimeException.class, () -> consumer.onEvent(message, acknowledgment));
        verify(acknowledgment, never()).acknowledge();
    }

    private static WebhookResponse webhook() {
        return new WebhookResponse(
                UUID.randomUUID(), "HOOK", "https://example.com", List.of("a.b"), "whsec_test", true, null, null);
    }
}
