package com.webhookdelivery.kafka.producer;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class EventPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final long publishTimeoutMs;

    public EventPublisher(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${webhook.outbox.publish-timeout-ms}") long publishTimeoutMs) {
        this.kafkaTemplate = kafkaTemplate;
        this.publishTimeoutMs = publishTimeoutMs;
    }

    /** Blocks until the broker acks (acks=all) or the timeout expires; throws on failure. */
    public void publish(String topic, String key, String payload) {
        send(topic, key, payload).join();
    }

    /** Sends without waiting; the future fails if the broker does not ack within the timeout. */
    public CompletableFuture<?> send(String topic, String key, String payload) {
        return kafkaTemplate.send(topic, key, payload).orTimeout(publishTimeoutMs, TimeUnit.MILLISECONDS);
    }
}
