package com.webhookdelivery.db.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A company using the service; it owns its webhooks and events. */
@Entity
@Table(name = "tenants")
public class Tenant {

    @Id
    @UuidGenerator
    private UUID id;

    private String name;

    /** Unique public identifier chosen at registration, sent as X-Tenant-ID. */
    private String code;

    /** Only the SHA-256 hash is stored; the key itself is shown once. */
    @Column(name = "api_key_hash")
    private String apiKeyHash;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    protected Tenant() {
    }

    public Tenant(String name, String code, String apiKeyHash) {
        this.name = name;
        this.code = code;
        this.apiKeyHash = apiKeyHash;
        this.createdAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    /** Replaces the key hash, so the old API key stops working immediately. */
    public void rotateApiKey(String apiKeyHash) {
        this.apiKeyHash = apiKeyHash;
    }

    public String getCode() {
        return code;
    }

    public String getApiKeyHash() {
        return apiKeyHash;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
