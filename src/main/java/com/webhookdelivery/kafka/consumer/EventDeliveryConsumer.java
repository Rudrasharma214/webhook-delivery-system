package com.webhookdelivery.kafka.consumer;

import com.webhookdelivery.kafka.message.EventMessage;
import com.webhookdelivery.service.DeliveryService;
import com.webhookdelivery.service.WebhookConfigService;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class EventDeliveryConsumer {

    private final JsonMapper jsonMapper;
    private final WebhookConfigService webhookConfigService;
    private final DeliveryService deliveryService;
    private final ExecutorService deliveryThreads;

    public EventDeliveryConsumer(
            JsonMapper jsonMapper,
            WebhookConfigService webhookConfigService,
            DeliveryService deliveryService,
            @Value("${webhook.delivery.threads}") int threads) {
        this.jsonMapper = jsonMapper;
        this.webhookConfigService = webhookConfigService;
        this.deliveryService = deliveryService;
        this.deliveryThreads = Executors.newFixedThreadPool(threads);
    }

    /** Calls the event's webhooks side by side; commits only after all are logged and the status is refreshed. */
    @KafkaListener(topics = "${webhook.kafka.topics.events}", concurrency = "${webhook.delivery.consumers}")
    public void onEvent(String message, Acknowledgment acknowledgment) {
        EventMessage event = jsonMapper.readValue(message, EventMessage.class);
        CompletableFuture<?>[] deliveries =
                webhookConfigService.findActive(event.tenantId(), event.eventType()).stream()
                        .map(webhook -> CompletableFuture.runAsync(
                                () -> deliveryService.deliver(event, message, webhook, DeliveryService.FIRST_ATTEMPT),
                                deliveryThreads))
                        .toArray(CompletableFuture<?>[]::new);
        // Waits for every call, then throws if any of them failed.
        CompletableFuture.allOf(deliveries).join();
        deliveryService.refreshEventStatus(event.eventId());
        acknowledgment.acknowledge();
    }

    @PreDestroy
    public void close() {
        deliveryThreads.close();
    }
}
