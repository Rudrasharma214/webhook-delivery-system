package com.webhookdelivery.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.webhookdelivery.db.dto.request.IngestEventRequest;
import com.webhookdelivery.db.entity.Event;
import com.webhookdelivery.db.repository.EventRepository;
import com.webhookdelivery.db.repository.OutboxEventRepository;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class EventServiceTest {

    @Mock
    EventRepository eventRepository;

    @Mock
    OutboxEventRepository outboxEventRepository;

    @Mock
    TransactionTemplate transactionTemplate;

    @Mock
    StringRedisTemplate redisTemplate;

    @Mock
    ValueOperations<String, String> values;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final UUID tenantId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();
    private final String cacheKey = "idempotency:" + tenantId + ":order-1";

    @Mock
    Event stored;

    private IngestEventRequest request;
    private EventService service;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(stored.getId()).thenReturn(eventId);
        when(stored.getEventType()).thenReturn("a.b");
        request = new IngestEventRequest("a.b", jsonMapper.readTree("{}"));
        service = new EventService(
                eventRepository,
                outboxEventRepository,
                transactionTemplate,
                jsonMapper,
                "events",
                redisTemplate,
                60_000);
    }

    @Test
    void cachedKeyReturnsTheOriginalEventWithoutWriting() {
        when(values.get(cacheKey)).thenReturn(eventId.toString());
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(stored));

        assertThat(service.ingest(tenantId, "order-1", request).eventType()).isEqualTo("a.b");

        verifyNoInteractions(transactionTemplate);
        verify(eventRepository, never()).findByTenantIdAndIdempotencyKey(any(), anyString());
    }

    @Test
    void cacheMissFallsBackToTheDatabaseAndRemembersTheKey() {
        when(eventRepository.findByTenantIdAndIdempotencyKey(tenantId, "order-1"))
                .thenReturn(Optional.of(stored));

        service.ingest(tenantId, "order-1", request);

        verifyNoInteractions(transactionTemplate);
        verify(values).set(cacheKey, eventId.toString(), Duration.ofMinutes(1));
    }

    @Test
    void redisOutageStillReturnsTheExistingEvent() {
        when(values.get(cacheKey)).thenThrow(new RedisConnectionFailureException("down"));
        when(eventRepository.findByTenantIdAndIdempotencyKey(tenantId, "order-1"))
                .thenReturn(Optional.of(stored));

        assertThat(service.ingest(tenantId, "order-1", request).eventType()).isEqualTo("a.b");
    }
}
