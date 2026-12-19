# Flow 4: Delivery

How a saved event reaches the tenant's webhooks.

## Sequence

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant P as Outbox poller
    participant DB as PostgreSQL
    participant K as Kafka
    participant C as Delivery consumer
    participant R as Redis
    participant W as Webhook URL

    loop every second
        P->>DB: lock up to 100 NEW outbox rows
        P->>K: publish to webhook.events (key = tenant id)
        P->>DB: mark the rows PUBLISHED
    end

    K->>C: event message
    C->>R: active webhooks for this event type (database on a miss)
    loop each webhook
        C->>DB: already delivered?
        C->>W: POST signed body
        W-->>C: response
        C->>DB: insert delivery log row
    end
    C->>DB: update the event status
    C->>K: commit the offset
```

## The request a receiver gets

The body is the event: `eventId`, `tenantId`, `eventType` and `payload`.

| Header | Value |
|---|---|
| `Content-Type` | `application/json` |
| `X-Webhook-Delivery-Id` | Id of this attempt, the same as the delivery log row |
| `X-Webhook-Timestamp` | Unix time in seconds |
| `X-Webhook-Signature` | `sha256=` + hex HMAC-SHA256 of `timestamp + "." + body`, keyed with the webhook secret |

## Rules

| Rule | Detail |
|---|---|
| Success | Any 2xx answer. Redirects are not followed |
| Timeouts | 2 seconds to connect, 5 seconds for the response |
| Order of work | Webhooks of one event are called one after another, so a slow one delays the next |
| Outbox | `FOR UPDATE SKIP LOCKED` lets several app copies poll without taking the same row |
| Transactions | No database transaction is open during the HTTP call |
| At least once | A crash can repeat a message. A webhook that already has a `SUCCESS` row is skipped |

## When something goes wrong

| Problem | What happens |
|---|---|
| The receiver fails or times out | Retried, see [flow 5](05-retry-and-dlq.md) |
| Publishing to Kafka fails | The batch stays `NEW` and is published again on a later poll |
| No webhook wants this event type | Nothing is sent, no log row is written and the event stays `PENDING` |
| The consumer itself throws (for example Redis is down) | Spring Kafka's default error handler tries the record a few times and then skips it. The event stays `PENDING` |
