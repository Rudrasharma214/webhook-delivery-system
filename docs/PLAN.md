# Webhook Delivery System — Build Plan

## Overview

A multi-tenant webhook delivery system. Companies register webhook URLs, and the system delivers events to them reliably using Kafka — with retries, dead-letter handling, failure tracking, idempotency, HMAC signing, and tenant isolation.

## Real-World Analogy

Razorpay notifying Zomato when a payment succeeds → that notification is a webhook. This project is the engine that sends it reliably.

---

## Tech Stack

| Layer            | Tech                    | Role                                                                                      |
| ---------------- | ----------------------- | ----------------------------------------------------------------------------------------- |
| API & Workers    | Java 25 + Spring Boot 4 | REST APIs, Kafka consumers, HTTP delivery client, retry scheduler                         |
| Message Queue    | Apache Kafka            | Durable event ingestion, async fan-out, retry/DLQ topics                                  |
| Database         | PostgreSQL              | System of record for tenants, configs, events, outbox, and logs                           |
| Cache            | Redis                   | Caching active `webhook_configs` per tenant, idempotency lookup, optional rate limiting |
| Containerization | Docker + Docker Compose | Local PostgreSQL, Kafka, Zookeeper, and Redis stack                                       |

---

## Project Structure

```text
webhook-delivery-system/
├── src/main/java/com/webhookdelivery/
│   ├── WebhookDeliveryApplication.java
│   ├── config/                        # All config beans (Kafka, Redis, DataSource, HttpClient)
│   ├── web/                           # HTTP layer only (controllers + ApiKeyAuthFilter)
│   ├── service/                       # Business logic
│   ├── db/                            # Entities, repositories, and request/response DTOs
│   ├── kafka/                         # Kafka producers & consumers
│   ├── client/                        # Outbound HTTP calls (WebhookHttpClient)
│   └── util/                          # Pure helpers, no Spring deps (Hmac, ApiKey, Idempotency)
├── src/main/resources/
│   ├── application.properties
│   └── db/migration/  # Flyway/SQL schema migrations
├── Dockerfile
├── docker-compose.yaml
├── pom.xml
├── docs/PLAN.md
└── README.md
```

---

## Database Schema

- `tenants` — `id` (UUID PK), `name`, `code` (globally unique, uppercase, sent as the `X-Tenant-ID` header), `api_key_hash` (or `api_key` with unique index), `created_at`
- `webhook_configs` — `id` (UUID PK), `tenant_id` (FK → `tenants`), `url`, `event_types` (`TEXT[]` or join table), `secret` (used for HMAC-SHA256 signing), `is_active`, `created_at`
- `events` — `id` (UUID PK), `tenant_id` (FK → `tenants`), `event_type`, `payload` (`JSONB`), `idempotency_key` (unique with `tenant_id`), `status` (`PENDING`, `DELIVERED`, `PARTIAL_FAILURE`, `FAILED`), `created_at`
- `outbox_events` — `id` (UUID PK), `event_id` (FK → `events`), `topic`, `payload` (`JSONB`), `status` (`NEW`, `PUBLISHED`), `created_at`, `published_at`
- `delivery_logs` — `id` (UUID PK), `event_id` (FK → `events`), `webhook_config_id` (FK → `webhook_configs`), `attempt_number`, `status` (`SUCCESS`, `FAILED`, `RETRY_SCHEDULED`, `DLQ`), `response_code` (nullable for timeouts/network errors), `error_message` (nullable), `next_retry_at` (nullable), `delivered_at`

---

## Architecture & Key Flows

### 1. Event Ingestion & Outbox Pattern

1. Client calls `POST /events` with `X-Tenant-ID` and an API key (`X-API-Key`) and optional `Idempotency-Key` header.
2. Check Redis (and fall back to DB unique constraint on `(tenant_id, idempotency_key)`) to reject/return existing result for duplicate requests.
3. In a single PostgreSQL transaction, insert into `events` and `outbox_events`.
4. An outbox publisher polls unpublished `outbox_events` (using `FOR UPDATE SKIP LOCKED`) and publishes to Kafka topic `webhook.events` (partitioned by `tenant_id`), then marks the outbox row `PUBLISHED`.

### 2. Fan-Out & HTTP Delivery

1. Delivery consumer reads from `webhook.events`.
2. Look up active `webhook_configs` for `(tenant_id, event_type)` — read-through from Redis (`tenant:{id}:webhooks`), invalidated whenever a webhook config is created/updated/toggled.
3. For each matching `webhook_config`:
   - Compute HMAC-SHA256 signature over `timestamp + "." + payload` using `webhook_configs.secret` and send `X-Webhook-Signature`, `X-Webhook-Timestamp`, and `X-Webhook-Delivery-Id`.
   - Execute HTTP `POST` with bounded connect/read timeouts (e.g., 2s connect / 5s read) so a slow receiver does not stall workers.
   - Persist an immutable row in `delivery_logs` for every attempt.

### 3. Retry & Dead Letter Queue (DLQ)

- Do **not** `Thread.sleep` inside a Kafka consumer (which blocks the partition and breaks tenant isolation).
- Instead, on a non-2xx response or timeout:
  - Record the failed attempt in `delivery_logs` with `next_retry_at` using exponential backoff (**1 min → 5 min → 30 min**).
  - Route to either tiered Kafka retry topics (`webhook.retry.1m`, `webhook.retry.5m`, `webhook.retry.30m`) or a DB-backed retry poller that re-queues due deliveries for `(event_id, webhook_config_id)`.
- After **3 failed retries** (4 attempts in total: 1 initial + 3 retries), publish the delivery metadata to `webhook.dlq`, mark the delivery status as `DLQ`, and expose it for inspection/manual replay.

### 4. Tenant Isolation

- Partition `webhook.events` by `tenant_id` (or dispatch per-webhook delivery jobs with per-tenant concurrency limits / circuit breakers) so one tenant's failing or slow endpoint cannot starve deliveries for healthy tenants.

---

## Build Phases

### Phase 1 — Foundation (Day 1)

- [X] Spring Boot 4 / Java 25 project setup (WebMVC, JPA/Flyway, PostgreSQL, Kafka, Redis, Actuator dependencies)
- [X] `Dockerfile` + `docker-compose.yaml`: App container + PostgreSQL + Kafka + Zookeeper + Redis
- [X] Run everything via Docker Compose, verify DB, Kafka, and Redis connections

### Phase 2 — Core APIs & Outbox (Day 2–3)

- [X] `POST /tenants` — register tenant (name + unique code), generate API key
- [X] `POST /webhooks` (tenant via `X-Tenant-ID` header) — register webhook URL, event types, and signing secret (Redis cache invalidation moved to Phase 3)
- [X] `POST /events` — authenticate tenant, save to `events` + `outbox_events` in one transaction
- [X] Outbox poller — publish `outbox_events` to Kafka topic `webhook.events`

### Phase 3 — Delivery Engine (Day 4–5)

- [X] Kafka consumer — consumes from `webhook.events`, fetches active matching `webhook_configs` via Redis cache (invalidated on webhook create)
- [X] HTTP delivery — POST payload to each matching endpoint with strict timeouts
- [X] Log every attempt in `delivery_logs` (`webhook_config_id`, `attempt_number`, `status`, `response_code`, `error_message`, `delivered_at`)

### Phase 4 — Retry + DLQ (Day 6–7)

- [X] On failure → schedule retry with exponential backoff (1min → 5min → 30min) without blocking Kafka partitions (listener container pause/resume)
- [X] After 3 retries → move to `webhook.dlq` Dead Letter Queue; roll the event status up to DELIVERED / PARTIAL_FAILURE / FAILED once every webhook is terminal
- [X] `GET /events/{id}/logs` — delivery history API per event and webhook config

### Phase 5 — Polish & Security (Day 8)

- [X] HMAC-SHA256 signature (`X-Webhook-Signature` + timestamp) on each outgoing webhook request
- [X] Idempotency key (`Idempotency-Key` + `(tenant_id, idempotency_key)` constraint + Redis check) to prevent duplicate ingestion/delivery
- [X] Architecture diagram in the [high-level design](architecture-and-design/HLD.md)
- [X] Postman collection (or `curl`/HTTP test suite) for all APIs

---

## Key Concepts to Understand

- **Outbox pattern** — save event + outbox record in one DB transaction before publishing to Kafka (guarantees at-least-once durability without dual-write bugs)
- **Idempotency** — deduplicating ingestion via `Idempotency-Key` and deduplicating delivery via `X-Webhook-Delivery-Id` so retries don't cause double processing
- **Exponential backoff** — wait longer between each retry (1m → 5m → 30m) without blocking consumer threads
- **Dead Letter Queue** — parking lot (`webhook.dlq`) for deliveries that exhausted all retries, enabling alerting and replay
- **Tenant isolation** — strict HTTP timeouts, per-tenant partitioning/concurrency limits, and independent per-webhook retry tracking so one tenant's failures don't affect others

---

## Interview Talking Points

- Why Kafka + Outbox over a simple DB cron job?
- What happens if the worker crashes mid-delivery (after HTTP POST succeeds, before logging)?
- How do you prevent duplicate ingestion and duplicate webhook processing on the receiver side?
- Why shouldn't you sleep inside a Kafka consumer for retries, and how do delayed retry topics / retry schedulers solve it?
- How do you scale this to handle 1M+ events/day while preserving tenant isolation?
