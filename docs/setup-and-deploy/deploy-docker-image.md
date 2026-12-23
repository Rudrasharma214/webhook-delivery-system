# Deploy with a Docker Image

How to build the service as a Docker image and run it on a server. For running everything on your own machine, see
[local-setup.md](local-setup.md).

## 1. What the image contains

The [Dockerfile](../../Dockerfile) has two stages:

| Stage | Base image | What it does |
|---|---|---|
| Build | `maven:3.9-eclipse-temurin-25` | Downloads the dependencies, compiles the code, runs the unit tests and builds the jar |
| Run | `eclipse-temurin:25-jre` | Contains only the Java runtime, `curl` (for the health check) and the jar |

The image contains **only the application**. PostgreSQL, Kafka and Redis are not part of it, so you point the app at
them with environment variables.

## 2. What the app needs at runtime

| Dependency | Needed for | Notes |
|---|---|---|
| PostgreSQL 17 | All data | The schema is created and updated automatically by Flyway when the app starts |
| Apache Kafka | Event queue, retry queues, dead-letter queue | Topics are created automatically if the broker allows it |
| Redis 7 | Cache, idempotency lookup, rate limits | Required. If it is down, rate limiting and the idempotency lookup are skipped, but delivery and webhook changes fail until it is back |

## 3. Build the image

From the project root:

```bash
docker build -t webhook-delivery-system:1.0.0 .
```

The build fails if a unit test fails, so a built image has passing tests.

To publish it to a registry so a server can pull it (replace `registry.example.com/team` with yours):

```bash
docker tag webhook-delivery-system:1.0.0 registry.example.com/team/webhook-delivery-system:1.0.0
docker push registry.example.com/team/webhook-delivery-system:1.0.0
```

## 4. Settings

The app reads everything from environment variables. Defaults are in `src/main/resources/application.properties`.

### Must be set for a real deployment

| Variable | Why |
|---|---|
| `ADMIN_API_KEY` | Key for the `/admin` endpoints. Set a long random value. If it is not set, the admin API is off |
| `WEBHOOK_SECRET_KEY` | Encrypts webhook signing secrets. At least 32 characters, or the app does not start. Keep it safe: changing or losing it makes stored secrets unreadable |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | PostgreSQL connection. Do not keep the default password |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka address, for example `kafka-1:9092` |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | Redis connection |

### Optional

| Variable | Default | Meaning |
|---|---|---|
| `SERVER_PORT` | 8080 | HTTP port |
| `FORWARD_HEADERS_STRATEGY` | `none` | `native` behind a load balancer, so rate limits see the real client IP |
| `WEBHOOK_ALLOW_PRIVATE_URLS` | `false` | Allows webhooks to private and local addresses. Keep it `false` in production |
| `WEBHOOK_EVENTS_PARTITIONS` | 6 | Partitions of `webhook.events` |
| `WEBHOOK_DELIVERY_CONSUMERS`, `WEBHOOK_DELIVERY_THREADS` | 6, 32 | Event consumers and parallel HTTP calls per app copy |
| `DB_POOL_SIZE` | 10 | Database connections per app copy |
| `WEBHOOK_RETRY_1M_DELAY_MS`, `WEBHOOK_RETRY_5M_DELAY_MS`, `WEBHOOK_RETRY_30M_DELAY_MS` | 60000, 300000, 1800000 | Delay before each retry |
| `WEBHOOK_CONNECT_TIMEOUT_MS`, `WEBHOOK_READ_TIMEOUT_MS` | 2000, 5000 | Timeouts when calling a receiver |
| `WEBHOOK_OUTBOX_POLL_INTERVAL_MS`, `WEBHOOK_OUTBOX_BATCH_SIZE` | 100, 500 | How often and how many outbox rows are published |
| `WEBHOOK_REQUEST_MAX_BYTES` | 262144 | Largest accepted request body |
| `WEBHOOK_OUTBOX_MAX_MESSAGE_BYTES` | 500000 | Larger messages are set aside. Keep it below half of Kafka's message limit |
| `KAFKA_MAX_POLL_RECORDS` | 10 | Records a consumer takes at a time |
| `WEBHOOK_CACHE_TTL_MS` | 300000 | How long the webhook cache lives |
| `WEBHOOK_IDEMPOTENCY_TTL_MS` | 86400000 | How long Redis remembers an `Idempotency-Key` |
| `WEBHOOK_CORS_ALLOWED_ORIGINS` | Swagger Editor and localhost | Browser origins allowed to call the API, comma separated |
| `RATE_LIMIT_IP_PER_SECOND` | 100 | Requests per second per IP |
| `RATE_LIMIT_LOGIN_FAILURES`, `RATE_LIMIT_ADMIN_FAILURES`, `RATE_LIMIT_REGISTER_LIMIT` | 10, 5, 5 | Limits that trigger a block |
| `RATE_LIMIT_BLOCK_SECONDS` | 3600 | How long a block lasts |
| `KAFKA_CONSUMER_GROUP` | `webhook-delivery-workers` | Consumer group shared by all copies of the app |

## 5. Run the container

```bash
docker run -d --name webhook-app -p 8080:8080 \
  -e DB_HOST=db.internal -e DB_NAME=webhook_delivery -e DB_USER=webhook -e DB_PASSWORD='<password>' \
  -e KAFKA_BOOTSTRAP_SERVERS=kafka.internal:9092 \
  -e REDIS_HOST=redis.internal \
  -e ADMIN_API_KEY='<long-random-value>' \
  -e WEBHOOK_SECRET_KEY='<another-long-random-value>' \
  webhook-delivery-system:1.0.0
```

Check it:

```bash
curl http://localhost:8080/actuator/health
```

`"status":"UP"` means the app reached the database and Redis (the health check covers both). The image's own health check calls the same URL.

## 6. Before you go live

| Check | Why |
|---|---|
| Put the app behind HTTPS (a load balancer or reverse proxy) | API keys and secrets travel in headers |
| Restrict access to PostgreSQL, Kafka and Redis | Only the app needs to reach them |
| Check the partitions of `webhook.events` | The app creates or grows it to `WEBHOOK_EVENTS_PARTITIONS`. The other topics get the broker's default |
| Run more than one copy for availability | Copies are safe to run side by side: the outbox poller and Kafka consumers coordinate on their own |
| Behind a proxy, set `FORWARD_HEADERS_STRATEGY=native` | Otherwise every client looks like the proxy. Only do this when all requests come through your proxy, because `X-Forwarded-For` from a private address is trusted |
| Back up PostgreSQL | It is the only place events and delivery history are kept |

## 7. Updating

1. Build and push a new image with a new tag.
2. Start the new container with the same settings. Flyway applies any new migration on startup.
3. Stop the old container.

An event that was accepted but not yet delivered is kept in the database and Kafka, so a restart does not lose it.
Never edit a migration that has already been applied; add a new one instead.
