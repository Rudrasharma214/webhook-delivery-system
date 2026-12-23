package com.webhookdelivery.service;

import com.webhookdelivery.db.entity.OutboxEvent;
import com.webhookdelivery.db.repository.OutboxEventRepository;
import com.webhookdelivery.kafka.producer.EventPublisher;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes NEW outbox rows to Kafka and marks them PUBLISHED. A failed send rolls back the batch
 * for the next poll, so delivery is at-least-once: consumers must tolerate duplicates.
 */
@Service
public class OutboxPollerService {

    private final OutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final int batchSize;

    public OutboxPollerService(
            OutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            @Value("${webhook.outbox.batch-size}") int batchSize) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${webhook.outbox.poll-interval-ms}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> batch = outboxEventRepository.findUnpublishedForUpdate(batchSize);
        // The whole batch is sent before waiting, so it costs about one round trip instead of one per row.
        CompletableFuture<?>[] sends = batch.stream()
                .map(row -> eventPublisher.send(row.getTopic(), row.getMessageKey(), row.getPayload()))
                .toArray(CompletableFuture<?>[]::new);
        CompletableFuture.allOf(sends).join();
        batch.forEach(OutboxEvent::markPublished);
    }
}
