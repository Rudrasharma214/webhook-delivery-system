package com.webhookdelivery.service;

import com.webhookdelivery.db.entity.OutboxEvent;
import com.webhookdelivery.db.enums.EventStatus;
import com.webhookdelivery.db.repository.EventRepository;
import com.webhookdelivery.db.repository.OutboxEventRepository;
import com.webhookdelivery.kafka.producer.EventPublisher;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(OutboxPollerService.class);

    private final OutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final EventRepository eventRepository;
    private final int batchSize;
    private final int maxMessageBytes;

    public OutboxPollerService(
            OutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            EventRepository eventRepository,
            @Value("${webhook.outbox.batch-size}") int batchSize,
            @Value("${webhook.outbox.max-message-bytes}") int maxMessageBytes) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.eventRepository = eventRepository;
        this.batchSize = batchSize;
        this.maxMessageBytes = maxMessageBytes;
    }

    @Scheduled(fixedDelayString = "${webhook.outbox.poll-interval-ms}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> batch = new ArrayList<>();
        for (OutboxEvent row : outboxEventRepository.findUnpublishedForUpdate(batchSize)) {
            if (isTooLarge(row)) {
                setAside(row);
            } else {
                batch.add(row);
            }
        }
        // The whole batch is sent before waiting, so it costs about one round trip instead of one per row.
        CompletableFuture<?>[] sends = batch.stream()
                .map(row -> eventPublisher.send(row.getTopic(), row.getMessageKey(), row.getPayload()))
                .toArray(CompletableFuture<?>[]::new);
        CompletableFuture.allOf(sends).join();
        batch.forEach(OutboxEvent::markPublished);
    }

    private boolean isTooLarge(OutboxEvent row) {
        return row.getPayload().getBytes(StandardCharsets.UTF_8).length > maxMessageBytes;
    }

    // Kafka would refuse this row on every poll, and the whole batch would be rolled back with it.
    private void setAside(OutboxEvent row) {
        log.error("Event {} is too large to publish and will not be delivered", row.getEventId());
        row.markFailed();
        eventRepository.updateStatus(row.getEventId(), EventStatus.FAILED);
    }
}
