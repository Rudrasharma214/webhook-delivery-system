# Local Setup

Run the whole service on your machine with Docker Compose. You do **not** need Java or Maven installed.

## 1. What you need

| Requirement | Notes |
|---|---|
| Docker with Docker Compose | The commands below use `docker-compose` |
| About 4 GB of free memory | PostgreSQL, Redis, Zookeeper, Kafka and the app all run as containers |
| Free ports | 8080, 5432, 6379, 2181 and 9092 |

## 2. Start the stack

From the project root:

```bash
docker-compose -f docker-compose.yaml up -d --build
```

The first run builds the app image (compiles the code and runs the unit tests) and downloads the other images, so it
takes a few minutes. Kafka needs about 20 seconds to become healthy, and the app starts after it.

Check that it is ready:

```bash
curl http://localhost:8080/actuator/health
```

You want `"status":"UP"`. If you get a connection error, wait a little and try again.

## 3. What is running

| Container | Port | Purpose |
|---|---|---|
| `webhook-app` | 8080 | The service |
| `webhook-postgres` | 5432 | Database (user, password and database are all `webhook` by default) |
| `webhook-redis` | 6379 | Cache and rate-limit counters |
| `webhook-kafka` | 9092 | Message queue, reachable from your machine |
| `webhook-zookeeper` | 2181 | Kafka's coordinator |

The database schema is created automatically on startup by Flyway, and the Kafka topics are created automatically on
first use.

## Try the API in your browser

[playground/index.html](../../playground/index.html) is one page for registering a tenant, adding webhooks, sending
events and watching the delivery attempts. With the stack running, serve it from the project root:

```bash
python3 -m http.server 5050 --bind 127.0.0.1 --directory playground
```

Then open http://localhost:5050. It must be this address, because it is the one the API allows. The page keeps the
API key in your browser's local storage, so use it for local testing only.

## 4. Settings

Everything is configured with environment variables. The defaults are in `src/main/resources/application.properties`
and `docker-compose.yaml`. Set a variable in front of the command to change it:

```bash
ADMIN_API_KEY=my-admin-key docker-compose up -d
```

| Setting | Default | What it does |
|---|---|---|
| `ADMIN_API_KEY` | `local-admin-key` (in Compose) | Key for the `/admin` endpoints |
| `WEBHOOK_SECRET_KEY` | a local-only key (in Compose) | Encrypts webhook secrets. Changing it makes existing webhooks unreadable |
| `WEBHOOK_ALLOW_PRIVATE_URLS` | `false` | Set to `true` to register `localhost` or private-network webhook URLs for testing |
| `WEBHOOK_RETRY_1M_DELAY_MS`, `WEBHOOK_RETRY_5M_DELAY_MS`, `WEBHOOK_RETRY_30M_DELAY_MS` | 60000, 300000, 1800000 | Delay before each retry. Use small values to see retries quickly |
| `RATE_LIMIT_IP_PER_SECOND` | 100 | Requests per second allowed from one IP |
| `RATE_LIMIT_LOGIN_FAILURES`, `RATE_LIMIT_ADMIN_FAILURES`, `RATE_LIMIT_REGISTER_LIMIT` | 10, 5, 5 | Limits that trigger a block |
| `RATE_LIMIT_BLOCK_SECONDS` | 3600 | How long a block lasts |

The full list is in [deploy-docker-image.md](deploy-docker-image.md).

## 5. Format and lint the code

```bash
docker run --rm -v "$PWD":/app -v webhook-m2:/root/.m2 -w /app maven:3.9-eclipse-temurin-25 mvn -B spotless:apply checkstyle:check
```

`spotless:apply` rewrites the Java files to the project style. `checkstyle:check` prints warnings only.

## 6. Stop and reset

| Goal | Command |
|---|---|
| Stop, keep the data | `docker-compose -f docker-compose.yaml down` |
| Stop and **delete all data** (database and Redis) | `docker-compose -f docker-compose.yaml down -v` |
| Start again from a clean image | `docker-compose -f docker-compose.yaml down -v --rmi local`, then the start command |
| Clear a rate-limit block | `docker-compose exec redis redis-cli FLUSHALL` |
| See the app logs | `docker-compose logs -f app` |

## 7. Troubleshooting

| Problem | Cause and fix |
|---|---|
| `Connection refused` right after starting | The app is still starting. Wait for the health check to say `UP` |
| Every request returns `429` | Your IP was blocked for too many failed logins or signups. Clear it with the `FLUSHALL` command above |
| `401` on a request that used to work | The API key was rotated, or the tenant code is wrong. Codes are case-sensitive |
| `POST /tenants` returns `409` | The tenant code is already taken. Pick another |
| Flyway reports a checksum error after editing the migration | The database still has the old version. Reset with `down -v` |
| A port is already in use | Stop the program using it, or change the left-hand number of the port in `docker-compose.yaml` |
