# Webhook Delivery System

A multi-tenant service that delivers webhooks reliably, built with Java, Spring Boot, PostgreSQL, Kafka and Redis.

## What is it?

Applications often need to tell other systems that something happened, such as "payment succeeded" or "order shipped".
They do it with a **webhook**: an HTTP call to a URL the other system provides.

This project is a service that does that job for many companies (tenants) at once. A tenant registers its URLs, sends an
event to one API and gets an immediate answer. The service delivers the event in the background.

## Why?

Sending a webhook looks like one HTTP call, until something goes wrong:

- The receiver is down or slow.
- The application crashes before the call is made.
- The same event gets sent twice.
- Someone else sends a fake request to the receiver.

Every team that sends webhooks has to solve these problems again. This service solves them in one place.

## The idea

| Problem | Answer |
|---|---|
| Events get lost | Save the event first, then deliver it (outbox pattern) |
| Receivers fail | Retry after 1, 5 and 30 minutes, then keep it in a dead-letter queue |
| Slow receivers block the sender | Accept the event right away and deliver through Kafka |
| Duplicate events | An optional idempotency key |
| Fake requests | Every delivery is signed with the webhook's secret |
| "Did it arrive?" | Every attempt is logged |

Delivery is **at least once**, so a receiver should ignore an `eventId` it has already handled.

## Run it

You only need Docker:

```bash
docker-compose up -d --build
```

## Documentation

- [High-level design](docs/architecture-and-design/HLD.md): architecture and how it works
- [Data model](docs/architecture-and-design/database/data-model.md): tables and relationships
- [API spec](docs/api-and-events/openapi.yaml) and [Postman collection](docs/api-and-events/webhook-delivery.postman_collection.json)
- [Kafka events](docs/api-and-events/kafka-events-asyncapi.yaml): topics and messages
- [Local setup](docs/setup-and-deploy/local-setup.md) and [deployment](docs/setup-and-deploy/deploy-docker-image.md)
- [Test scripts and reports](docs/testing-and-reports/test-scripts.md)

## Code of conduct

Please read the [Code of Conduct](CODE_OF_CONDUCT.md) before contributing.

## License

[MIT](LICENSE)
