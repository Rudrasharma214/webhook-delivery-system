package com.webhookdelivery.web.controller;

import com.webhookdelivery.db.dto.request.IngestEventRequest;
import com.webhookdelivery.db.dto.response.EventResponse;
import com.webhookdelivery.service.EventService;
import com.webhookdelivery.web.filter.ApiKeyAuthFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Event ingestion: POST /events. */
@RestController
@RequestMapping("/events")
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    /** Saves the event and answers 202; delivery happens later. A repeated Idempotency-Key returns the first event. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public EventResponse ingest(
            @RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId,
            @RequestHeader(name = "Idempotency-Key", required = false) @Size(min = 1, max = 255) String idempotencyKey,
            @Valid @RequestBody IngestEventRequest request) {
        return eventService.ingest(tenantId, idempotencyKey, request);
    }
}
