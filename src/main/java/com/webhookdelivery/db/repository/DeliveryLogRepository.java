package com.webhookdelivery.db.repository;

import com.webhookdelivery.db.entity.DeliveryLog;
import com.webhookdelivery.db.enums.DeliveryStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Database access for delivery attempts; rows are only inserted and read. */
public interface DeliveryLogRepository extends JpaRepository<DeliveryLog, UUID> {

    // Guards against delivering the same event to the same webhook again.
    boolean existsByEventIdAndWebhookConfigIdAndStatus(UUID eventId, UUID webhookConfigId, DeliveryStatus status);

    // Full history of an event, grouped by webhook in attempt order.
    List<DeliveryLog> findByEventIdOrderByWebhookConfigIdAscAttemptNumberAsc(UUID eventId);
}
