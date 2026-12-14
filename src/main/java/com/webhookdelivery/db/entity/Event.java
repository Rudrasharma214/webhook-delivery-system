package com.webhookdelivery.db.entity;

import com.webhookdelivery.db.enums.EventStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.UUID;

/** An event sent in by a tenant; only its status changes after it is saved. */
@Entity
@Table(name = "events")
public class Event {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "tenant_id", updatable = false)
    private UUID tenantId;

    @Column(name = "event_type", updatable = false)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(updatable = false)
    private String payload;

    /** Optional; unique per tenant, so a repeated request does not create a second event. */
    @Column(name = "idempotency_key", updatable = false)
    private String idempotencyKey;

    /** Stays PENDING until every webhook has succeeded or reached the DLQ. */
    @Enumerated(EnumType.STRING)
    private EventStatus status;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    protected Event() {
    }

    public Event(UUID tenantId, String eventType, String payload, String idempotencyKey) {
        this.tenantId = tenantId;
        this.eventType = eventType;
        this.payload = payload;
        this.idempotencyKey = idempotencyKey;
        this.status = EventStatus.PENDING;
        this.createdAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public EventStatus getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
