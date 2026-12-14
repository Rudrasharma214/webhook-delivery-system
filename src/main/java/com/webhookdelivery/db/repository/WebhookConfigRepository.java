package com.webhookdelivery.db.repository;

import com.webhookdelivery.db.entity.WebhookConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Database access for webhooks; every query here skips soft-deleted rows. */
public interface WebhookConfigRepository extends JpaRepository<WebhookConfig, UUID> {

    // Active webhooks of a tenant, the candidates for delivering a new event.
    List<WebhookConfig> findByTenantIdAndActiveTrueAndDeletedAtIsNull(UUID tenantId);

    // All webhooks of a tenant, oldest first, including inactive ones.
    List<WebhookConfig> findByTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(UUID tenantId);

    // One webhook by its code; scoped by tenant so tenants cannot see each other's.
    Optional<WebhookConfig> findByTenantIdAndCodeAndDeletedAtIsNull(UUID tenantId, String code);
}
