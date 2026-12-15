# CLAUDE.md

Project instructions and conventions for `webhook-delivery-system`.

## Overview
A multi-tenant webhook delivery system built with **Java 25** and **Spring Boot 4.0.10**, using **PostgreSQL 17**, **Apache Kafka**, **Redis 7**, and **Flyway**, packaged and run via **Docker Compose** (no local Java or Maven installation required).

## Build & Run Commands
- Build Docker image (compiles Java 25 and runs Maven tests):
  ```bash
  docker build -t webhook-delivery-system:dev .
  ```
- Start full stack (`postgres`, `redis`, `zookeeper`, `kafka`, `app`):
  ```bash
  docker-compose -f docker-compose.yaml up -d --build
  ```
- Stop stack:
  ```bash
  docker-compose -f docker-compose.yaml down
  ```
- Format and lint the Java code (runs Maven in a container):
  ```bash
  docker run --rm -v "$PWD":/app -v webhook-m2:/root/.m2 -w /app maven:3.9-eclipse-temurin-25 mvn -B spotless:apply checkstyle:check
  ```
- Health check:
  ```bash
  curl http://localhost:8080/actuator/health
  ```

## Project Structure (Layer-Based)
```text
src/main/java/com/webhookdelivery/
├── WebhookDeliveryApplication.java
├── config/                        # KafkaConfig, RedisConfig, DataSourceConfig, HttpClientConfig, CorsConfig
├── web/
│   ├── controller/                # REST controllers (Tenant, Webhook, Event, Log, Admin)
│   └── filter/                    # RateLimitFilter, ApiKeyAuthFilter, AdminKeyAuthFilter
├── service/                       # Business logic (Tenant, WebhookConfig, Event, OutboxPoller, Delivery, Retry, Log, RateLimit)
├── db/
│   ├── entity/                    # JPA entities (Tenant, WebhookConfig, Event, OutboxEvent, DeliveryLog)
│   ├── enums/                     # Status enums (EventStatus, OutboxStatus, DeliveryStatus)
│   ├── repository/                # Spring Data JPA repositories
│   └── dto/
│       ├── request/               # Request DTOs
│       └── response/              # Response DTOs
├── kafka/
│   ├── message/                   # Kafka message records (EventMessage, RetryMessage, DlqMessage)
│   ├── producer/                  # EventPublisher
│   └── consumer/                  # EventDeliveryConsumer, RetryConsumer, DlqConsumer
├── client/                        # Outbound HTTP client (WebhookHttpClient)
└── util/                          # Pure stateless helpers, no Spring deps (HmacUtil, ApiKeyGenerator, IdempotencyUtil, RetryTiers, EventStatusRollup)

src/main/resources/
├── application.properties         # Env-driven configuration (${ENV_VAR:default})
└── db/migration/                  # Flyway SQL migrations (V1__init_schema.sql, ...)
```

## Engineering & Coding Rules
1. **Strict layer separation (`web` → `service` → `db` / `kafka` / `client` / `util`):** Keep controllers thin (HTTP + `@Valid` only), business logic in `service/`, persistence and DTOs in `db/`, messaging in `kafka/`, outbound HTTP in `client/`, and pure stateless helpers (no Spring dependencies) in `util/`. Never expose JPA entities from controllers—always map to DTOs.
2. **Clear, readable logic:** Favor shallow nesting and early returns over deep `if/else` chains. Keep methods short and single-purpose.
3. **No extra variables or over-engineering:** Only declare variables, fields, and classes that are actively used. Use Java `record`s for DTOs and avoid speculative abstractions or unused boilerplate.
4. **Constructor injection only:** Use `final` fields with constructor injection (no `@Autowired` field injection).
5. **Validate early & fail loudly:** Validate request DTOs at the HTTP boundary (`@Valid`), return clear HTTP status codes, and never silently swallow exceptions.
6. **Env-driven configuration:** Never hardcode credentials, URLs, topic names, or timeouts in Java code—bind them from `application.properties` / environment variables.
7. **Non-blocking & manual Kafka commits:** Never call `Thread.sleep` inside a Kafka consumer. Keep `enable-auto-commit=false` and route retries through `webhook.retry.1m` → `webhook.retry.5m` → `webhook.retry.30m` before `webhook.dlq`.
8. **Short DB transactions & immutable logs:** Never perform outbound HTTP calls inside an open database transaction, and never update existing `delivery_logs` rows—insert a new row for every delivery attempt.

## Spring Boot 4 Conventions
- Use Spring Boot 4 starter names from `pom.xml`: `spring-boot-starter-webmvc`, `spring-boot-starter-webmvc-test`, and `spring-boot-starter-flyway` (required in Spring Boot 4 for Flyway auto-configuration).
- Custom Actuator health indicators live under `org.springframework.boot.health.contributor` (not `org.springframework.boot.actuate.health`).
- Spring Boot 4 defaults to Jackson 3 (`tools.jackson.*`) if configuring object mappers directly.

## Reference
See `docs/PLAN.md` for database schema, architecture flows, build phases, and interview talking points.
