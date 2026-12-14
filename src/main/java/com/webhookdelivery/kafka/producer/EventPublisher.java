package com.webhookdelivery.kafka.producer;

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
        kafkaTemplate
                .send(topic, key, payload)
                .orTimeout(publishTimeoutMs, TimeUnit.MILLISECONDS)
                .join();
    }
}
