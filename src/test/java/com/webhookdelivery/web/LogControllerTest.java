package com.webhookdelivery.web;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.webhookdelivery.db.entity.DeliveryLog;
import com.webhookdelivery.db.entity.Event;
import com.webhookdelivery.db.enums.DeliveryStatus;
import com.webhookdelivery.db.repository.DeliveryLogRepository;
import com.webhookdelivery.db.repository.EventRepository;
import com.webhookdelivery.service.LogService;
import com.webhookdelivery.service.TenantService;
import com.webhookdelivery.web.controller.LogController;
import com.webhookdelivery.web.filter.ApiKeyAuthFilter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Real filter, controller and LogService; only the persistence and tenant lookups are mocked. */
@ExtendWith(MockitoExtension.class)
class LogControllerTest {

    @Mock
    EventRepository eventRepository;

    @Mock
    DeliveryLogRepository deliveryLogRepository;

    @Mock
    TenantService tenantService;

    private final UUID tenantA = UUID.randomUUID();
    private final UUID tenantB = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        LogController controller = new LogController(new LogService(eventRepository, deliveryLogRepository));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .addFilters(new ApiKeyAuthFilter(tenantService))
                .build();
    }

    @Test
    void ownerGetsTheDeliveryLogsOfTheirEvent() throws Exception {
        UUID webhookId = UUID.randomUUID();
        when(tenantService.authenticate("acme", "key-a")).thenReturn(Optional.of(tenantA));
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(new Event(tenantA, "a.b", "{}", null)));
        when(deliveryLogRepository.findByEventIdOrderByWebhookConfigIdAscAttemptNumberAsc(eventId))
                .thenReturn(List.of(
                        new DeliveryLog(
                                UUID.randomUUID(),
                                eventId,
                                webhookId,
                                1,
                                DeliveryStatus.RETRY_SCHEDULED,
                                500,
                                "HTTP 500",
                                null,
                                null),
                        new DeliveryLog(
                                UUID.randomUUID(),
                                eventId,
                                webhookId,
                                2,
                                DeliveryStatus.SUCCESS,
                                200,
                                null,
                                null,
                                null)));

        mockMvc.perform(get("/events/{id}/logs", eventId)
                        .header("X-Tenant-ID", "acme")
                        .header("X-API-Key", "key-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].webhookConfigId").value(webhookId.toString()))
                .andExpect(jsonPath("$[0].status").value("RETRY_SCHEDULED"))
                .andExpect(jsonPath("$[1].attemptNumber").value(2))
                .andExpect(jsonPath("$[1].status").value("SUCCESS"));
    }

    @Test
    void anotherTenantsEventIsNotFoundAndItsLogsAreNeverRead() throws Exception {
        when(tenantService.authenticate("acme", "key-a")).thenReturn(Optional.of(tenantA));
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(new Event(tenantB, "a.b", "{}", null)));

        mockMvc.perform(get("/events/{id}/logs", eventId)
                        .header("X-Tenant-ID", "acme")
                        .header("X-API-Key", "key-a"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(deliveryLogRepository);
    }

    @Test
    void unknownEventIsNotFound() throws Exception {
        when(tenantService.authenticate("acme", "key-a")).thenReturn(Optional.of(tenantA));
        when(eventRepository.findById(eventId)).thenReturn(Optional.empty());

        mockMvc.perform(get("/events/{id}/logs", eventId)
                        .header("X-Tenant-ID", "acme")
                        .header("X-API-Key", "key-a"))
                .andExpect(status().isNotFound());
    }

    @Test
    void missingApiKeyOrTenantCodeIsUnauthorized() throws Exception {
        mockMvc.perform(get("/events/{id}/logs", eventId)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/events/{id}/logs", eventId).header("X-API-Key", "key-a"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/events/{id}/logs", eventId).header("X-Tenant-ID", "acme"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(eventRepository, deliveryLogRepository);
    }
}
