-- FAILED: the message is too large to publish, so the poller sets it aside instead of retrying it forever.
ALTER TABLE outbox_events DROP CONSTRAINT outbox_events_status_check;
ALTER TABLE outbox_events ADD CONSTRAINT outbox_events_status_check CHECK (status IN ('NEW', 'PUBLISHED', 'FAILED'));
