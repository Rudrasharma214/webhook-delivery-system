package com.webhookdelivery.db.entity;

import com.webhookdelivery.db.enums.DeliveryStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * One row per delivery attempt. Rows are insert-only: {@link Immutable} makes Hibernate ignore updates.
 */
@Entity
@Immutable
@Table(name = "delivery_logs")
public class DeliveryLog {

    @Id
    private UUID id;

    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "webhook_config_id")
    private UUID webhookConfigId;

    /** 1 is the first delivery; higher numbers are retries. */
    @Column(name = "attempt_number")
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    private DeliveryStatus status;

    @Column(name = "response_code")
    private Integer responseCode;

    @Column(name = "error_message")
    private String errorMessage;

    /** Set only on RETRY_SCHEDULED rows. */
    @Column(name = "next_retry_at")
    private OffsetDateTime nextRetryAt;

    @Column(name = "delivered_at")
    private OffsetDateTime deliveredAt;

    @Column(name = "created_at")
    private OffsetDateTime createdAt;

    protected DeliveryLog() {}

    /** The caller assigns the id: it is sent as X-Webhook-Delivery-Id before the attempt is logged. */
    public DeliveryLog(
            UUID id,
            UUID eventId,
            UUID webhookConfigId,
            int attemptNumber,
            DeliveryStatus status,
            Integer responseCode,
            String errorMessage,
            OffsetDateTime nextRetryAt,
            OffsetDateTime deliveredAt) {
        this.id = id;
        this.eventId = eventId;
        this.webhookConfigId = webhookConfigId;
        this.attemptNumber = attemptNumber;
        this.status = status;
        this.responseCode = responseCode;
        this.errorMessage = errorMessage;
        this.nextRetryAt = nextRetryAt;
        this.deliveredAt = deliveredAt;
        this.createdAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public UUID getWebhookConfigId() {
        return webhookConfigId;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public DeliveryStatus getStatus() {
        return status;
    }

    public Integer getResponseCode() {
        return responseCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public OffsetDateTime getNextRetryAt() {
        return nextRetryAt;
    }

    public OffsetDateTime getDeliveredAt() {
        return deliveredAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
