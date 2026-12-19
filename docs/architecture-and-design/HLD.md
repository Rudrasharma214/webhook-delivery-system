# Webhook Delivery System: High-Level Design

## 1. What is this service?

Companies (called **tenants**) want to tell *other systems* when something happens, for example "payment succeeded".
This service does that for them, reliably.

1. A tenant registers one or more **webhooks**: a URL plus the event types it wants to hear about.
2. The tenant's backend sends an **event** to this service (`POST /events`).
3. The service delivers the event to every matching webhook URL, signs each request, **retries** failures with growing
   delays, and keeps a **log of every attempt**.

The tenant gets one fast answer ("accepted") and does not wait for, or worry about, the receivers.

| Goal | How the service meets it |
|---|---|
| Never lose an event | The event and its outbox row are saved in one database transaction (outbox pattern) |
| Survive slow or broken receivers | Retries after 1, 5 and 30 minutes, then a dead-letter queue |
| Receivers can trust the sender | Every request is signed with HMAC-SHA256 |
| Tenants cannot see each other's data | Every query is scoped to the authenticated tenant |
| Abuse is contained | Per-IP rate limits and temporary blocks |
| Everything is traceable | One immutable log row per delivery attempt |

## 2. Technology

| Part | Choice | Used for |
|---|---|---|
| Language / framework | Java 25, Spring Boot 4 | The application |
| Database | PostgreSQL 17 with Flyway | Tenants, webhooks, events, outbox, delivery logs |
| Messaging | Apache Kafka (with Zookeeper) | Event queue, retry queues, dead-letter queue |
| Cache | Redis 7 | Webhook cache, idempotency lookup, rate-limit counters |
| Packaging | Docker Compose | One command starts the whole stack |

## 3. Architecture at a glance

Read it top to bottom, following the numbers. The failure path is dotted.

```text
    ┌────────────────────────────────┐
    │         Tenant backend         │
    └────────────────────────────────┘
                     │  1.  POST /events
                     ▼
    ╔════════════════════════════════╗                      ┌──────────────────────────────────┐
    ║            REST API            ║                      │              Redis               │
    ║ filters, controllers, services ║                      │          webhook cache           │
    ║        saves the event         ║◄────────────────────►│        idempotency lookup        │
    ║        and answers 202         ║                      │       rate-limit counters        │
    ╚════════════════════════════════╝                      └──────────────────────────────────┘
                     │  2.  save event + outbox row (one transaction)
                     ▼
    ┌────────────────────────────────┐
    │           PostgreSQL           │
    │   tenants, webhooks, events,   │
    │     outbox, delivery logs      │
    └────────────────────────────────┘
                     │  3.  read new rows (every second)
                     ▼
    ╔════════════════════════════════╗
    ║         Outbox poller          ║
    ║      marks rows published      ║
    ╚════════════════════════════════╝
                     │  4.  publish
                     ▼
    ┌────────────────────────────────┐
    │             Kafka              │
    │         webhook.events         │
    └────────────────────────────────┘
                     │  5.  consume
                     ▼
    ╔════════════════════════════════╗                      ┌──────────────────────────────────┐
    ║        Delivery workers        ║                      │             Receiver             │
    ║   delivery + retry consumers   ║─── 6.  signed POST ─►│       tenant's webhook URL       │
    ║  find webhooks (Redis cache)   ║                      └──────────────────────────────────┘
    ║ log every attempt (PostgreSQL) ║┄┄┄ out of attempts ┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┄┐
    ╚════════════════════════════════╝                                        ▼
        ┆ fails: retry later      ┆ back when due           ┌──────────────────────────────────┐
        ▼                         ▲                         │              Kafka               │
    ┌────────────────────────────────┐                      │ webhook.dlq (dead-letter queue)  │
    │             Kafka              │                      └──────────────────────────────────┘
    │  webhook.retry.1m / 5m / 30m   │
    └────────────────────────────────┘
```

| Symbol | Meaning |
|---|---|
| `╔══╗` double box | A part of this service. The REST API, outbox poller and delivery workers are all one Spring Boot application, and it can run as several identical copies. |
| `┌──┐` single box | Infrastructure or an outside system: the database, Redis, Kafka and the receiver. |
| `──►` solid arrow | The normal path. |
| `┆ ┄┄` dotted line | The failure path. |

| Step | What happens |
|---|---|
| 1 | The tenant's backend sends an event. |
| 2 | The REST API saves the event and an outbox row in one transaction, then answers **202** straight away. |
| 3 to 4 | The outbox poller reads new rows every second and publishes them to Kafka. |
| 5 | A delivery worker consumes the event and finds the tenant's webhooks for that event type. |
| 6 | The worker sends one signed request to each webhook URL and logs the result. |
| Failure | A failed attempt goes to a retry topic and comes back when it is due. After the last attempt it goes to `webhook.dlq`. |

## 4. Main flows

### 4.1 Registering (one time)

1. `POST /tenants` with a name and a unique **code**. The response contains the **API key, shown only once**
   (only its SHA-256 hash is stored).
2. `POST /webhooks` (authenticated) with a code, a URL and event types. The response contains the webhook's
   **signing secret, shown only once**.

A tenant that loses its API key asks the support team, who rotate it with `POST /admin/tenants/{code}/rotate-key`.

### 4.2 Sending an event and delivering it

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant T as Tenant backend
    participant A as REST API
    participant DB as PostgreSQL
    participant P as Outbox poller
    participant K as Kafka
    participant C as Delivery consumer
    participant R as Receiver

    T->>A: POST /events (X-Tenant-ID, X-API-Key, optional Idempotency-Key)
    A->>DB: save event + outbox row (one transaction)
    A-->>T: 202 Accepted (event id, status PENDING)

    loop every second
        P->>DB: lock new outbox rows
        P->>K: publish to webhook.events
        P->>DB: mark rows published
    end

    K->>C: event message
    C->>C: find the tenant's active webhooks for this event type
    C->>R: POST signed body (attempt 1)
    R-->>C: 2xx
    C->>DB: log SUCCESS
    C->>DB: update event status
    C->>K: commit offset
```

The tenant's request ends at step 3. Everything below it happens in the background, which is why the API can answer in
milliseconds even when receivers are slow.

### 4.3 When delivery fails: retries and the dead-letter queue

A delivery attempt fails when the receiver answers with anything other than 2xx, times out
(2 s to connect, 5 s to read) or cannot be reached. Each webhook is retried **independently**.

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
flowchart LR
    A1["Attempt 1<br/>immediately"] -->|fails| Q1["webhook.retry.1m"]
    Q1 -->|"after 1 min"| A2["Attempt 2"]
    A2 -->|fails| Q5["webhook.retry.5m"]
    Q5 -->|"after 5 min"| A3["Attempt 3"]
    A3 -->|fails| Q30["webhook.retry.30m"]
    Q30 -->|"after 30 min"| A4["Attempt 4"]
    A4 -->|fails| DLQ[("webhook.dlq")]
    A1 -->|"2xx"| OK(["SUCCESS"])
    A2 -->|"2xx"| OK
    A3 -->|"2xx"| OK
    A4 -->|"2xx"| OK
```

- **Four attempts in total** over about 36 minutes.
- **No sleeping.** A retry message carries the time it is due. If it is not due yet, the consumer pauses that retry
  queue and resumes at the due time, so no thread is ever blocked.
- **Fresh data every time.** A retry re-reads the webhook, so a changed URL or secret is used. A webhook that was
  deleted or deactivated meanwhile goes straight to the dead-letter queue.
- **No double delivery.** Before each attempt the service checks whether this event already succeeded for this webhook.

### 4.4 What the tenant sees

`GET /events/{eventId}/logs` returns one row per attempt (status, HTTP code, error, next retry time).
The event's own status is rolled up from its webhooks:

| Event status | Meaning |
|---|---|
| `PENDING` | At least one webhook has not finished yet |
| `DELIVERED` | Every webhook succeeded |
| `PARTIAL_FAILURE` | Some succeeded, some ended in the dead-letter queue |
| `FAILED` | Every webhook ended in the dead-letter queue |

## 5. Request protection

Every request passes the same chain before it reaches a controller:

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
flowchart LR
    REQ["Request"] --> CORS["CORS"]
    CORS --> RL["Rate limit<br/>per IP"]
    RL --> AUTH["Authentication"]
    AUTH --> CTRL["Controller"]
    RL -.->|"too many"| E429["429 + Retry-After"]
    AUTH -.->|"bad credentials"| E401["401"]
```

| Layer | Rule |
|---|---|
| IP wall | 100 requests per second per IP, on every endpoint except health checks |
| Failed logins | More than 10 wrong API keys in a minute blocks that IP from tenant endpoints for 1 hour |
| Admin | More than 5 wrong admin keys in a minute blocks that IP from `/admin` for 1 hour |
| Signup | More than 5 `POST /tenants` calls per hour per IP blocks signup for 1 hour |
| Tenant authentication | `X-Tenant-ID` (the tenant code) + `X-API-Key`, compared against a stored hash in constant time |
| Admin authentication | `X-Admin-Key` against the `ADMIN_API_KEY` setting; with no key set the admin API is off |
| Webhook URLs | Private and local addresses are refused at registration and again before every delivery |
| Secrets at rest | Webhook signing secrets are encrypted (AES-GCM) in the database and the cache |

All limits are settings (`RATE_LIMIT_*`). If Redis is down, limiting is skipped rather than blocking everyone.

## 6. Data model

Five tables, created by the Flyway migration `V1__init_schema.sql`. Every column, the relationships and the rules are
in [data-model.md](database/data-model.md).

| Table | Stores |
|---|---|
| `tenants` | The companies using the service, with the hash of each API key |
| `webhook_configs` | Each tenant's webhook URLs, subscribed event types and signing secrets |
| `events` | Every event a tenant sent in, with its delivery status |
| `outbox_events` | Messages waiting to be published to Kafka |
| `delivery_logs` | One immutable row per delivery attempt |

## 7. Where Redis is used

| Use | Key | Lifetime |
|---|---|---|
| Webhook cache (read-through) | `tenant:{tenantId}:webhooks:{eventType}` | 5 minutes, cleared on create, update and delete |
| Idempotency lookup | `idempotency:{tenantId}:{Idempotency-Key}` | 24 hours |
| Rate-limit counters and blocks | `ratelimit:...` | Seconds to 1 hour |

An empty Redis is harmless: everything is rebuilt from the database. A Redis that is **down** is different: rate limiting and
the idempotency lookup are skipped, but the webhook cache has no fallback, so delivery and webhook changes fail until it is back.

## 8. Key design decisions

| Decision | Why |
|---|---|
| **Outbox pattern** | Saving to the database and publishing to Kafka cannot be one transaction. Writing an outbox row in the same transaction, then publishing from it, means an accepted event is never lost. |
| **At-least-once delivery** | A crash after the receiver answered but before the log was written can cause a repeat. Receivers should ignore an `eventId` they have already handled. |
| **Idempotency key (optional)** | A client that retries `POST /events` with the same key gets the first event back instead of creating a second one. The database constraint guarantees it; Redis only makes the lookup quick. |
| **Retry topics, not sleeps** | One topic per delay, with pause and resume, keeps consumers free and the delay logic simple. |
| **Kafka key = tenant id** | Events of one tenant stay in order within a partition. |
| **Tenant is never taken from the URL or body** | It comes only from the authenticated headers, so one tenant cannot name another. |
| **404 for another tenant's data** | Answering "not found" instead of "forbidden" does not reveal that the data exists. |
| **Short transactions** | No HTTP call is ever made while a database transaction is open. |

## 9. Scope and roadmap

### 9.1 Done in version 1.0.0

| Area | What is in |
|---|---|
| Tenants | Self-service signup with a unique code, API-key authentication, support-assisted key rotation |
| Webhooks | Create, list, get, update, soft delete and activate or deactivate, per tenant, with a signing secret |
| Events | Ingestion with an optional idempotency key, answered with 202 straight away |
| Delivery | Outbox pattern, Kafka, one signed request per webhook, a log row for every attempt |
| Reliability | Retries after 1, 5 and 30 minutes without blocking a thread, then a dead-letter queue, with an event status rolled up from all its webhooks |
| Security | HMAC-SHA256 signatures, hashed API keys, encrypted webhook secrets, blocking of private webhook addresses, tenant isolation, per-IP rate limits and blocks, trusted-proxy support |
| Operations | Docker Compose stack, Flyway migrations, health endpoint, settings from environment variables |
| Documentation and tests | OpenAPI and AsyncAPI specs, Postman collection, four test scripts with HTML reports |

### 9.2 Ideas for upcoming versions

These are candidates, not commitments, grouped by theme.

| Theme | Idea | What it adds |
|---|---|---|
| Reliability | Consume `webhook.dlq`, with an API to replay a dead-lettered delivery | Failed deliveries can be inspected and re-sent, and tenants can be alerted |
| Reliability | Send records that a consumer cannot process to the dead-letter queue instead of skipping them | No message is silently dropped |
| Reliability | Fall back to the database when Redis is down for the webhook cache | Delivery keeps working during a Redis outage |
| Scale | Deliver from one message per webhook instead of one per event | A slow receiver cannot delay other events in its partition |
| Scale | Per-tenant delivery limits and a circuit breaker for receivers that keep failing | One slow tenant cannot use up the delivery capacity of the others |
| Security | Rotate a webhook's signing secret, optionally with an overlap period | A leaked secret can be replaced without recreating the webhook |
| Security | Protect `POST /tenants` with an admin key or an invitation | Only approved companies can sign up |
| API | A required event code that is unique per tenant, with `GET /events/{code}` | Stronger duplicate protection, and an event can be looked up directly |
| API | Compare the body when an idempotency key is reused, and answer 409 on a mismatch | A reused key with different data is reported instead of ignored |
| API | Show the webhook code in the delivery logs and keep the delivery id the same across retries | Easier to read the logs, and receivers can de-duplicate on the delivery id |
| Operations | Metrics and alerts for delivery latency, failures and the size of the dead-letter queue | Problems are seen before tenants report them |

## 10. Related documents

| Document | What it covers |
|---|---|
| [../api-and-events/openapi.yaml](../api-and-events/openapi.yaml) | Every REST endpoint, request, response and error (open in Swagger Editor) |
| [../api-and-events/kafka-events-asyncapi.yaml](../api-and-events/kafka-events-asyncapi.yaml) | Every Kafka topic and message (open in AsyncAPI Studio) |
| [flows/](flows/) | Each flow in detail: [onboarding](flows/01-tenant-onboarding.md), [webhooks](flows/02-webhook-management.md), [ingestion](flows/03-event-ingestion.md), [delivery](flows/04-delivery.md), [retries](flows/05-retry-and-dlq.md), [rate limiting](flows/06-rate-limiting.md) |
| [data-model.md](database/data-model.md) | Every table and column |
| [../setup-and-deploy/local-setup.md](../setup-and-deploy/local-setup.md) | Run the service on your machine |
| [../setup-and-deploy/deploy-docker-image.md](../setup-and-deploy/deploy-docker-image.md) | Build the Docker image and run it on a server |
| [../testing-and-reports/test-scripts.md](../testing-and-reports/test-scripts.md) | The test scripts, their scenarios and HTML reports |
| [../PLAN.md](../PLAN.md) | Build phases and design notes |
| [../../CLAUDE.md](../../CLAUDE.md) | Code structure and engineering rules |
