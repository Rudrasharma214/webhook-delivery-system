package com.webhookdelivery.kafka.message;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Value of each record on webhook.events (key = tenantId). */
public record EventMessage(UUID eventId, UUID tenantId, String eventType, JsonNode payload) {}
