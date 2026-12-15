package com.webhookdelivery.web.controller;

import com.webhookdelivery.db.dto.response.DeliveryLogResponse;
import com.webhookdelivery.service.LogService;
import com.webhookdelivery.web.filter.ApiKeyAuthFilter;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Delivery history of one event: GET /events/{eventId}/logs. */
@RestController
@RequestMapping("/events/{eventId}/logs")
public class LogController {

    private final LogService logService;

    public LogController(LogService logService) {
        this.logService = logService;
    }

    /** Delivery attempts for the event, ordered by webhook config then attempt number. */
    @GetMapping
    public List<DeliveryLogResponse> list(
            @PathVariable UUID eventId, @RequestAttribute(ApiKeyAuthFilter.TENANT_ID_ATTRIBUTE) UUID tenantId) {
        return logService
                .findByEvent(tenantId, eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
    }
}
