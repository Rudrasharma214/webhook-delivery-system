package com.webhookdelivery.db.repository;

import com.webhookdelivery.db.entity.WebhookConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookConfigRepository extends JpaRepository<WebhookConfig, UUID> {

    List<WebhookConfig> findByTenantIdAndActiveTrueAndDeletedAtIsNull(UUID tenantId);

    List<WebhookConfig> findByTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(UUID tenantId);

    Optional<WebhookConfig> findByTenantIdAndCodeAndDeletedAtIsNull(UUID tenantId, String code);
}
