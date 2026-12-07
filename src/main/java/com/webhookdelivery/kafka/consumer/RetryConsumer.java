package com.webhookdelivery.kafka.consumer;

import com.webhookdelivery.kafka.message.RetryMessage;
import com.webhookdelivery.service.RetryService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;

/**
 * One listener (and container) per retry tier. Every message in a tier has the same delay, so due times
 * rise with the offset and only the head message ever has to wait. When the head is not due yet the
 * container is paused (no sleeping, polling continues) and the record is handed back with nack(0);
 * a scheduled resume re-delivers it once it is due. Ack mode is MANUAL.
 */
@Component
public class RetryConsumer {

    private final JsonMapper jsonMapper;
    private final RetryService retryService;
    private final KafkaListenerEndpointRegistry listenerRegistry;
    private final TaskScheduler taskScheduler;

    public RetryConsumer(JsonMapper jsonMapper,
                         RetryService retryService,
                         KafkaListenerEndpointRegistry listenerRegistry,
                         TaskScheduler taskScheduler) {
        this.jsonMapper = jsonMapper;
        this.retryService = retryService;
        this.listenerRegistry = listenerRegistry;
        this.taskScheduler = taskScheduler;
    }

    @KafkaListener(id = "retry-1m", idIsGroup = false, topics = "${webhook.kafka.topics.retry-1m}")
    public void onRetry1m(String message, Acknowledgment acknowledgment) {
        handle("retry-1m", message, acknowledgment);
    }

    @KafkaListener(id = "retry-5m", idIsGroup = false, topics = "${webhook.kafka.topics.retry-5m}")
    public void onRetry5m(String message, Acknowledgment acknowledgment) {
        handle("retry-5m", message, acknowledgment);
    }

    @KafkaListener(id = "retry-30m", idIsGroup = false, topics = "${webhook.kafka.topics.retry-30m}")
    public void onRetry30m(String message, Acknowledgment acknowledgment) {
        handle("retry-30m", message, acknowledgment);
    }

    private void handle(String listenerId, String message, Acknowledgment acknowledgment) {
        RetryMessage retry = jsonMapper.readValue(message, RetryMessage.class);
        Instant dueAt = retry.nextRetryAt().toInstant();
        if (dueAt.isAfter(Instant.now())) {
            pauseUntil(listenerId, dueAt, acknowledgment);
            return;
        }
        retryService.retry(retry);
        acknowledgment.acknowledge();
    }

    /** resume() is idempotent, so an extra or early resume only causes one harmless re-check of the head message. */
    private void pauseUntil(String listenerId, Instant dueAt, Acknowledgment acknowledgment) {
        MessageListenerContainer container = listenerRegistry.getListenerContainer(listenerId);
        if (!container.isPauseRequested()) {
            container.pause();
            taskScheduler.schedule(container::resume, dueAt);
        }
        acknowledgment.nack(Duration.ZERO);
    }
}
