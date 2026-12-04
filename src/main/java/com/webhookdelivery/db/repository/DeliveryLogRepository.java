package com.webhookdelivery.db.repository;

import com.webhookdelivery.db.entity.DeliveryLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DeliveryLogRepository extends JpaRepository<DeliveryLog, UUID> {
}
