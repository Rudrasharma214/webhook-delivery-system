-- V1: initial schema for the multi-tenant webhook delivery system.
-- gen_random_uuid() is built into PostgreSQL 13+, so no extension is required.

CREATE TABLE tenants (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name         TEXT        NOT NULL,
    -- Globally unique, uppercase; sent by clients as the X-Tenant-ID header.
    code         TEXT        NOT NULL,
    api_key_hash TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_tenants_code UNIQUE (code),
    CONSTRAINT uq_tenants_api_key_hash UNIQUE (api_key_hash)
);

CREATE TABLE webhook_configs (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   UUID        NOT NULL REFERENCES tenants (id),
    -- Caller-chosen, uppercase; identifies the webhook in API paths (/webhooks/{code}).
    code        TEXT        NOT NULL,
    url         TEXT        NOT NULL,
    event_types TEXT[]      NOT NULL CHECK (cardinality(event_types) > 0),
    secret      TEXT        NOT NULL,
    is_active   BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Soft delete: delivery_logs keep referencing the config.
    deleted_at  TIMESTAMPTZ
);

-- A code is unique per tenant among non-deleted webhooks, so a deleted webhook's code can be reused.
CREATE UNIQUE INDEX uq_webhook_configs_tenant_code ON webhook_configs (tenant_id, code) WHERE deleted_at IS NULL;

-- Fan-out lookup: active configs for a tenant (event_types matched in the query / cache).
CREATE INDEX idx_webhook_configs_tenant_active ON webhook_configs (tenant_id) WHERE is_active;

CREATE TABLE events (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID        NOT NULL REFERENCES tenants (id),
    event_type      TEXT        NOT NULL,
    payload         JSONB       NOT NULL,
    idempotency_key TEXT,
    status          TEXT        NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'DELIVERED', 'PARTIAL_FAILURE', 'FAILED')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- NULL idempotency keys are distinct, so requests without the header are never deduplicated.
    CONSTRAINT uq_events_tenant_idempotency_key UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX idx_events_tenant_created_at ON events (tenant_id, created_at DESC);

CREATE TABLE outbox_events (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id     UUID        NOT NULL REFERENCES events (id),
    topic        TEXT        NOT NULL,
    -- Kafka message key (tenant id) so webhook.events is partitioned per tenant.
    message_key  TEXT        NOT NULL,
    payload      JSONB       NOT NULL,
    status       TEXT        NOT NULL DEFAULT 'NEW'
        CHECK (status IN ('NEW', 'PUBLISHED')),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ
);

-- Outbox poller: oldest unpublished rows first (SELECT ... FOR UPDATE SKIP LOCKED).
CREATE INDEX idx_outbox_events_new ON outbox_events (created_at) WHERE status = 'NEW';
CREATE INDEX idx_outbox_events_event_id ON outbox_events (event_id);

-- Immutable: one row is inserted per delivery attempt and never updated.
CREATE TABLE delivery_logs (
    id                UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id          UUID        NOT NULL REFERENCES events (id),
    webhook_config_id UUID        NOT NULL REFERENCES webhook_configs (id),
    attempt_number    INT         NOT NULL CHECK (attempt_number > 0),
    status            TEXT        NOT NULL
        CHECK (status IN ('SUCCESS', 'FAILED', 'RETRY_SCHEDULED', 'DLQ')),
    response_code     INT,
    error_message     TEXT,
    next_retry_at     TIMESTAMPTZ,
    delivered_at      TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Delivery history per event and per (event, webhook config).
CREATE INDEX idx_delivery_logs_event_config ON delivery_logs (event_id, webhook_config_id, attempt_number);
CREATE INDEX idx_delivery_logs_webhook_config_id ON delivery_logs (webhook_config_id);
