package com.webhookdelivery.service;

import com.webhookdelivery.db.entity.OutboxEvent;
import com.webhookdelivery.db.repository.OutboxEventRepository;
import com.webhookdelivery.kafka.producer.EventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes NEW outbox rows to Kafka and marks them PUBLISHED.
 * If a send fails, the exception rolls back the whole batch and the rows are retried on the next poll
 * (at-least-once: consumers must tolerate duplicates, keyed by eventId).
 */
@Service
public class OutboxPollerService {

    private final OutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final int batchSize;

    public OutboxPollerService(OutboxEventRepository outboxEventRepository,
                               EventPublisher eventPublisher,
                               @Value("${webhook.outbox.batch-size}") int batchSize) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${webhook.outbox.poll-interval-ms}")
    @Transactional
    public void publishPending() {
        for (OutboxEvent outboxEvent : outboxEventRepository.findUnpublishedForUpdate(batchSize)) {
            eventPublisher.publish(outboxEvent.getTopic(), outboxEvent.getMessageKey(), outboxEvent.getPayload());
            outboxEvent.markPublished();
        }
    }
}
