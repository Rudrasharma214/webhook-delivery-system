package com.webhookdelivery.db.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "webhook_configs")
public class WebhookConfig {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "tenant_id", updatable = false)
    private UUID tenantId;

    private String code;

    private String url;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "event_types")
    private String[] eventTypes;

    private String secret;

    @Column(name = "is_active")
    private boolean active;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    protected WebhookConfig() {
    }

    public WebhookConfig(UUID tenantId, String code, String url, String[] eventTypes, String secret) {
        this.tenantId = tenantId;
        this.code = code;
        this.url = url;
        this.eventTypes = eventTypes;
        this.secret = secret;
        this.active = true;
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = createdAt;
    }

    public void update(String url, String[] eventTypes, boolean active) {
        this.url = url;
        this.eventTypes = eventTypes;
        this.active = active;
        this.updatedAt = OffsetDateTime.now();
    }

    public void markDeleted() {
        this.deletedAt = OffsetDateTime.now();
        this.updatedAt = deletedAt;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public String getCode() {
        return code;
    }

    public String getUrl() {
        return url;
    }

    public String[] getEventTypes() {
        return eventTypes;
    }

    public String getSecret() {
        return secret;
    }

    public boolean isActive() {
        return active;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
