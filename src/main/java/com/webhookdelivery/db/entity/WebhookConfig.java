package com.webhookdelivery.db.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/** A tenant's endpoint and the event types it subscribes to. */
@Entity
@Table(name = "webhook_configs")
public class WebhookConfig {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "tenant_id", updatable = false)
    private UUID tenantId;

    /** Chosen by the tenant; unique among that tenant's non-deleted webhooks. */
    private String code;

    private String url;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "event_types")
    private String[] eventTypes;

    /** Signs outgoing requests (X-Webhook-Signature), so it is encrypted rather than hashed. */
    @Convert(converter = SecretConverter.class)
    private String secret;

    /** Inactive webhooks receive no deliveries. */
    @Column(name = "is_active")
    private boolean active;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    /** Set on soft delete; null while the webhook exists. */
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    protected WebhookConfig() {}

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

    /** Replaces the editable fields; code and secret never change. */
    public void update(String url, String[] eventTypes, boolean active) {
        this.url = url;
        this.eventTypes = eventTypes;
        this.active = active;
        this.updatedAt = OffsetDateTime.now();
    }

    /** Soft delete: the row and its delivery history are kept. */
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
