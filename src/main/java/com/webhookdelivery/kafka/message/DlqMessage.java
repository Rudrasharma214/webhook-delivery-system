package com.webhookdelivery.kafka.message;

import java.util.UUID;

/** Delivery metadata published to webhook.dlq (key = tenantId) once every attempt has failed. */
public record DlqMessage(UUID eventId, UUID tenantId, UUID webhookConfigId, int attempts, String lastError) {
}
