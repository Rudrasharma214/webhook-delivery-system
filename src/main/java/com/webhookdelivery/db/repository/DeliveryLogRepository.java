package com.webhookdelivery.db.repository;

import com.webhookdelivery.db.entity.DeliveryLog;
import com.webhookdelivery.db.enums.DeliveryStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DeliveryLogRepository extends JpaRepository<DeliveryLog, UUID> {

    boolean existsByEventIdAndWebhookConfigIdAndStatus(UUID eventId, UUID webhookConfigId, DeliveryStatus status);

    List<DeliveryLog> findByEventIdOrderByWebhookConfigIdAscAttemptNumberAsc(UUID eventId);
}
