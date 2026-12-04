-- Kafka message key for each outbox row (tenant_id), so webhook.events is partitioned per tenant.
ALTER TABLE outbox_events ADD COLUMN message_key TEXT NOT NULL;
