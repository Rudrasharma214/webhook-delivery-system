package com.webhookdelivery.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.webhookdelivery.db.entity.OutboxEvent;
import com.webhookdelivery.db.enums.OutboxStatus;
import com.webhookdelivery.db.repository.OutboxEventRepository;
import com.webhookdelivery.kafka.producer.EventPublisher;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class OutboxPollerServiceTest {

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    private final EventPublisher publisher = mock(EventPublisher.class);
    private final OutboxPollerService poller = new OutboxPollerService(repository, publisher, 500);

    private final OutboxEvent first = row();
    private final OutboxEvent second = row();

    @Test
    void rowsArePublishedOnceTheBrokerHasAcceptedThem() {
        when(repository.findUnpublishedForUpdate(500)).thenReturn(List.of(first, second));
        doReturnForEverySend(CompletableFuture.completedFuture(null));

        poller.publishPending();

        verify(publisher, times(2)).send(anyString(), anyString(), anyString());
        assertEquals(OutboxStatus.PUBLISHED, first.getStatus());
        assertEquals(OutboxStatus.PUBLISHED, second.getStatus());
    }

    @Test
    void nothingIsMarkedWhenASendFails() {
        when(repository.findUnpublishedForUpdate(500)).thenReturn(List.of(first, second));
        doReturnForEverySend(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        assertThrows(RuntimeException.class, poller::publishPending);
        assertEquals(OutboxStatus.NEW, first.getStatus());
        assertEquals(OutboxStatus.NEW, second.getStatus());
    }

    private void doReturnForEverySend(CompletableFuture<?> result) {
        when(publisher.send(any(), any(), any())).thenAnswer(invocation -> result);
    }

    private static OutboxEvent row() {
        return new OutboxEvent(UUID.randomUUID(), "webhook.events", "tenant", "{}");
    }
}
