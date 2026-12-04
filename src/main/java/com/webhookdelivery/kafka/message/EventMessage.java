package com.webhookdelivery.kafka.message;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

/** Value of each record on webhook.events (key = tenantId). */
public record EventMessage(UUID eventId, UUID tenantId, String eventType, JsonNode payload) {
}
