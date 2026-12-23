# Flow 3: Event Ingestion

How an event is accepted: saved safely, answered quickly, delivered later.

## Sequence

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant T as Tenant
    participant A as REST API
    participant R as Redis
    participant DB as PostgreSQL

    T->>A: POST /events (eventType, payload, optional Idempotency-Key)
    opt has an Idempotency-Key
        A->>R: event id for this tenant and key?
        A->>DB: if not cached, look for an event with this key
    end
    alt the key was used before
        A-->>T: 202 with the first event
    else new event
        A->>DB: BEGIN
        A->>DB: insert event (status PENDING)
        A->>DB: insert outbox row (status NEW)
        A->>DB: COMMIT
        opt has an Idempotency-Key
            A->>R: remember the event id for 24 hours
        end
        A-->>T: 202 with the new event
    end
```

## Rules

| Rule | Detail |
|---|---|
| `eventType` | Required, up to 255 characters |
| `payload` | Required, must be a JSON object. It is delivered unchanged in meaning |
| `Idempotency-Key` | Optional header, 1 to 255 characters, unique per tenant |
| Reused key | Returns the first event, even if the body is different now |

## Why the outbox

The database and Kafka cannot be written in one transaction. So the API writes the event **and** a row describing the
Kafka message in one database transaction, and a separate job publishes that row ([flow 4](04-delivery.md)).
An accepted event therefore cannot be forgotten between the two systems.

## Duplicates

- The unique constraint `(tenant_id, idempotency_key)` is the real guarantee.
- Redis only makes the lookup fast. If Redis is down, the database is asked and ingestion keeps working.
- If two requests with the same key arrive together, one insert fails on the constraint and returns the other's event.

## Errors

| Status | When |
|---|---|
| 400 | Invalid `eventType`, `payload`, key or JSON |
| 401 | Missing or wrong tenant headers |
| 411 | The body is sent in chunks, without a `Content-Length` |
| 413 | The body is larger than 256 KB (`WEBHOOK_REQUEST_MAX_BYTES`) |
| 415 | The body is not sent as JSON |
