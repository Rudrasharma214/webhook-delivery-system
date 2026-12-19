# Flow 5: Retries and the Dead-Letter Queue

What happens after a failed delivery. Each webhook of an event is retried on its own.

## Sequence

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant D as Delivery service
    participant DB as PostgreSQL
    participant K as Kafka
    participant C as Retry consumer
    participant W as Webhook URL

    D->>W: attempt fails
    alt retries are left
        D->>DB: log RETRY_SCHEDULED with the next retry time
        D->>K: publish to the retry topic (attempt + 1)
        K->>C: retry message
        opt not due yet
            C->>C: pause this topic until the due time
        end
        C->>DB: read the webhook again
        C->>W: next attempt, newly signed
    else no retries are left
        D->>DB: log DLQ
        D->>K: publish to webhook.dlq
    end
```

## Schedule

| Attempt | When | Topic used to wait |
|---|---|---|
| 1 | Immediately | `webhook.events` |
| 2 | 1 minute after attempt 1 failed | `webhook.retry.1m` |
| 3 | 5 minutes after attempt 2 failed | `webhook.retry.5m` |
| 4 | 30 minutes after attempt 3 failed | `webhook.retry.30m` |
| Give up | Attempt 4 failed | `webhook.dlq` |

The delays are settings (`WEBHOOK_RETRY_*_DELAY_MS`).

## Rules

| Rule | Detail |
|---|---|
| No sleeping | A message that is not due pauses its listener and is read again on resume. After a restart it is read again too, because its offset was not committed |
| Current settings | The webhook is read from the database, so a new URL applies to pending retries |
| Deleted or inactive webhook | No HTTP call. The attempt is logged as `DLQ` |
| Dead-letter queue | Nothing consumes `webhook.dlq` yet. It holds the event, tenant, webhook, attempt count and last error |

## Event status

The status is worked out from the latest log row of every webhook.

| Status | Meaning |
|---|---|
| `PENDING` | At least one webhook has not finished |
| `DELIVERED` | All succeeded |
| `PARTIAL_FAILURE` | Some succeeded and some reached the DLQ |
| `FAILED` | All reached the DLQ |

To see the attempts, use `GET /events/{eventId}/logs`.
