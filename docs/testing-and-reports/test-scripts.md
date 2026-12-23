# Test Scripts

Four scripts in [../../test-scripts/](../../test-scripts/) test the running service from the outside, the way a real
client would. Each one writes an **HTML report** to a folder named after the day, inside
[../../test-scripts/reports/](../../test-scripts/reports/), when it finishes.

| Script | What it tests | Checks | Report |
|---|---|---|---|
| [api-tests.sh](../../test-scripts/api-tests.sh) | Every REST API: tenants, webhooks, events, delivery logs, admin and health, with errors, isolation, idempotency, concurrency and CORS | about 400 | `api-tests.html` |
| [retry-dlq-test.sh](../../test-scripts/retry-dlq-test.sh) | Retries, the dead-letter queue, the request signature, the event status | about 24 | `retry-dlq-test.html` |
| [rate-limit-test.sh](../../test-scripts/rate-limit-test.sh) | The per-IP blocks | 26 | `rate-limit-test.html` |
| [rps-test.sh](../../test-scripts/rps-test.sh) | Requests per second and latency of every API | none (measures) | `rps-test.html` |

All of them need the stack running (see [local-setup.md](../setup-and-deploy/local-setup.md)) plus `bash`, `curl` and
`python3`. **Run them one at a time:** they all send requests from your IP, and the rate limits would interfere.

## 1. The reports

- **What is in a report:** everything is a table.
  1. A PASSED, FAILED or COMPLETED badge, the number of checks passed and failed, the run time and the time it was generated.
  2. A **Failed checks** table (only when something failed) with everything needed to see why: the section, the check, the
     tenant, the API, the request, the response, the HTTP status and what went wrong.
  3. A **Summary by section** table: checks, passed, failed and a PASS or FAIL result for each section, with a link to it.
  4. One table per section. Each row is one check:

     | Column | What it shows |
     |---|---|
     | No. | The number of the check in its section |
     | Check | What was verified |
     | Tenant ID | The `X-Tenant-ID` the request was sent with (the tenant code), `admin` for admin calls, or a dash when none was sent |
     | API | The method (GET, POST, PUT, DELETE) and the endpoint |
     | Request data | The JSON body that was sent, plus the `Idempotency-Key` or `Origin` header when one was used |
     | Response data | The JSON the service answered with |
     | HTTP status | The status code the service answered with |
     | Result | PASS or FAIL |

     Checks that are not about one request, such as "all ids are distinct" or a database check, show a dash in the request
     columns. Calls made in parallel show the combined result, for example `1 x 201, 9 x 409`.
- **Secrets are hidden:** an `apiKey` or `secret` in a request or response is cut to its first characters, so a report is safe to share.
- **Where:** `test-scripts/reports/<date>/<script name>.html`, for example `reports/2026-12-18/api-tests.html`.
  A new run of the same script on the same day **overwrites** its report. Reports of earlier days are kept.
- **Always written:** even if the script stops early, for example because the stack is not running, the report says so.
- **How to open:** double-click the file. It is one self-contained page with no other files.
- **Another folder:** set `REPORT_DIR`, for example `REPORT_DIR=/tmp/reports test-scripts/api-tests.sh`.
- **Exit code:** unchanged. A script still exits 0 when everything passed and 1 otherwise, so it works in automation.

The code that builds the reports is in [../../test-scripts/lib/](../../test-scripts/lib/): `report.sh` collects results
while a script runs and `report.py` writes the page.

## 2. api-tests.sh

**Purpose:** proves that every REST API returns the right result for good input, the right error for bad input, and
never mixes up two tenants. It creates 10 tenants per run, with codes that carry a run id, so it can be
repeated without resetting the database.

**Start the stack with the rate limits raised**, because the script sends many wrong keys and creates many tenants:

```bash
WEBHOOK_ALLOW_PRIVATE_URLS=true RATE_LIMIT_IP_PER_SECOND=100000 RATE_LIMIT_LOGIN_FAILURES=100000 RATE_LIMIT_ADMIN_FAILURES=100000 RATE_LIMIT_REGISTER_LIMIT=100000 docker-compose up -d
```

```bash
test-scripts/api-tests.sh
```

Options: `BASE_URL` (default `http://localhost:8080`), `ADMIN_KEY` (default `local-admin-key`), `QUIET=1` to print
only failures.

| Section | Scenarios |
|---|---|
| 0. Stack is up | The health endpoint answers and reports `UP` |
| 1. Create 10 tenants | Each tenant gets a code, an id and a `whk_` API key; all keys and ids are different |
| 1b. Tenant failures | A duplicate code is 409 and the message names it; the same name with another code is allowed; invalid codes (lowercase, too short, spaces, dots, slashes, accents, empty, 65 characters) are 400 while 64 is accepted; missing, blank or too long names; malformed JSON, no body, wrong content type, wrong value types; unsupported methods |
| 2. Get the tenant | Each tenant sees only itself and never its API key |
| 2b. Authentication failures | No headers, only one of the two, a wrong key, one tenant's code with another's key, an unknown or lowercase code, a changed or empty key, an internal id instead of the code: all 401 with a clear message; extra unrelated headers are ignored |
| 3. Create webhooks | Nine tenants each create the same two webhook codes (allowed, codes are per tenant); the secret starts with `whsec_`; duplicate event types are removed; every secret is different |
| 3b. Webhook failures | A duplicate code inside one tenant is 409; invalid codes and URLs (`ftp:`, no scheme, junk, empty, `javascript:`, `http://`); missing or empty fields and event types; malformed JSON; plain `http` and `localhost` URLs are allowed; no headers or another tenant's key; wrong content type and methods |
| 4. List webhooks | Each tenant sees only its own, oldest first, without secrets; a tenant with none gets an empty list |
| 5. Get one webhook | Each tenant gets its own copy of a shared code; a webhook of another tenant, an unknown or lowercase code, or an internal id is 404 |
| 6. Update a webhook | The new URL, event types and active flag are saved and `updatedAt` moves; other tenants' webhooks do not change; repeating the update is safe; extra fields in the body are ignored; unknown or foreign webhooks are 404; invalid bodies are 400 and change nothing |
| 7. Delete a webhook | 204 with an empty body; the webhook disappears from get and list; other tenants are unaffected; deleting or updating it again is 404; the code can be reused, even twice; in the database the old rows are kept as history (this check needs Docker) |
| 8. Concurrency | Ten simultaneous creates of the same tenant code give exactly one 201 and nine 409, never a 500; the same for one webhook code; ten tenants creating the same webhook code in parallel all succeed |
| 9. CORS | A browser preflight from Swagger Editor is accepted without a key and echoes the origin and allows `X-API-Key`; another origin is rejected; a 401 still carries the CORS headers |
| 10. Admin: rotate a key | The old key stops working at once and the new one works; the webhooks stay; other tenants are unaffected; rotating twice leaves only the latest key valid; an unknown tenant is 404; a missing or wrong admin key, a tenant key, tenant headers, or an encoded path (`/%61dmin`) are 401 and rotate nothing |
| 11. Ingest an event | Each of the 10 tenants gets `202` with an id, its event type, status `PENDING` and a created time; all ids are different; a nested payload with unicode, arrays and null, an empty object, a 255-character event type and a 50 KB payload are all accepted |
| 11b. Event failures | A missing, empty, blank, 256-character, object or array `eventType`; a missing payload or a payload that is a string, number, array, `null` or `true`; an empty body object, malformed JSON, no body, a form-encoded body (415); no headers or another tenant's key (401); `GET`, `PUT` and `DELETE` on `/events` (405); a 256-character `Idempotency-Key` |
| 12. Idempotency | The same key returns the original event, even when the body is different; a different key, or no key, creates a new event; keys are per tenant, so tenant 2 gets its own event; 255-character keys and keys with slashes, colons and spaces work; ten simultaneous requests with one key create exactly one event and never a 500 |
| 13. Delivery logs | An event nobody subscribed to has an empty log; an event for a webhook that refuses connections shows attempt 1 as `RETRY_SCHEDULED` with the error, no HTTP code and a next retry time; another tenant's event, an unknown id and a malformed id are 404 or 400; no headers or another tenant's key (401); `POST` and `DELETE` are not allowed (405) |
| 14. Health and routes | The health endpoint needs no key and reports the database and Redis as `UP`; an unknown path is 404 with credentials and 401 without |

## 3. retry-dlq-test.sh

**Purpose:** proves the delivery guarantees: failed deliveries are retried with the right delays, end in the
dead-letter queue, are never repeated after a success, are signed, and set the right event status.

**Start the stack with short retry delays**, because the real ones add up to about 36 minutes:

```bash
WEBHOOK_ALLOW_PRIVATE_URLS=true WEBHOOK_RETRY_1M_DELAY_MS=5000 WEBHOOK_RETRY_5M_DELAY_MS=10000 WEBHOOK_RETRY_30M_DELAY_MS=15000 docker-compose up -d
```

```bash
test-scripts/retry-dlq-test.sh
```

It takes about a minute. Options: `BASE_URL`, `QUIET=1`, `TIMEOUT` (seconds to wait for a retry chain, default 150).
If you used other delays, export the same three variables before running it.

It uses [webhook.site](https://webhook.site) as an always-successful receiver. Without internet access the first
scenario still runs, with the failing webhook only. The event-status and dead-letter checks use Docker and are skipped
when it is not available.

| Scenario | What is checked |
|---|---|
| Setup | A tenant is registered and the receiver is prepared |
| A. One event, two webhooks (one succeeds, one always fails) | The failing webhook gets exactly 4 attempts, numbered 1 to 4: three `RETRY_SCHEDULED` and the last `DLQ`; retry rows have a next retry time and the last one does not; the connection error is recorded; each attempt waited at least its configured delay; the succeeding webhook has exactly one `SUCCESS` row and is never delivered again; the receiver got a **valid `X-Webhook-Signature`**; the log rows are ordered; the event status becomes `PARTIAL_FAILURE` (`FAILED` without the receiver); exactly one message for the event is on `webhook.dlq` |
| B. Webhook deleted while its retry is pending | The next retry goes straight to the dead-letter queue as attempt 2 with the reason "inactive or no longer exists", without any HTTP call; the event status becomes `FAILED` |

The report also shows the delivery log of each event as a table.

## 4. rate-limit-test.sh

**Purpose:** proves that an IP is blocked for the right behaviour and let back in afterwards.

**Start the stack with a short block time** so the last check is quick (it needs `docker-compose`, because it clears
the old counters from Redis first):

```bash
RATE_LIMIT_BLOCK_SECONDS=10 docker-compose up -d
```

```bash
test-scripts/rate-limit-test.sh
```

It takes about 20 seconds and waits for the app to be ready first. Options: `BASE_URL`, `BLOCK_SECONDS` (must match the
stack, default 10). It leaves your IP blocked for a few seconds at the end.

| Scenario | What is checked |
|---|---|
| Failed logins | 11 wrong API keys are answered 401 (the 11th creates the block); the next request is 429 and carries `Retry-After`; the health check is never limited |
| Failed admin keys | 6 wrong admin keys are answered 401 (the 6th creates the block); the next admin call is 429 |
| `POST /tenants` | 5 registrations succeed; the sixth is 429 |
| Blocks expire | After the block time the login scope accepts requests again (a wrong key is 401, not 429) |

The per-second IP wall (100 requests per second) is not tested here; run [rps-test.sh](#5-rps-testsh) on the default
limits to see it.

## 5. rps-test.sh

**Purpose:** measures how many requests per second each API handles and how long they take. It has no pass or fail:
it is a measurement.

For a clean measurement, raise the IP wall and the signup limit, otherwise you measure the rate limiter:

```bash
RATE_LIMIT_IP_PER_SECOND=100000 RATE_LIMIT_REGISTER_LIMIT=100000 docker-compose up -d
```

```bash
test-scripts/rps-test.sh
```

Options: `REQUESTS` (calls per API, default 200), `CONCURRENCY` (parallel calls, default 20), `TENANT_REQUESTS`
(`POST /tenants` calls, default 30), `BASE_URL`, `ADMIN_KEY`.

It tests `POST /tenants`, `GET /tenants`, `POST`, `GET`, `PUT` and `DELETE` on webhooks, `POST /events`,
`GET /events/{id}/logs`, the admin rotate-key and the health check. Event ingestion uses an event type that no webhook
subscribes to, so it measures ingestion only and starts no deliveries.

The report is one table with, for each API, the number of requests, the status codes, the requests per second and the
p50, p95 and maximum latency. Status codes that are not 2xx are shown in red. On the default limits you will see `429`
there, which shows the per-IP wall working.

## 6. Load test: finding where it breaks

[load/stress-test.js](../../test-scripts/load/stress-test.js) sends events at 50, 100, 200, 400, 800 and 1600 per
second, 30 seconds each, and stops at the first step where 1% of requests fail or p95 passes one second. It uses
[k6](https://k6.io) from Docker. [load/delivery-stats.sql](../../test-scripts/load/delivery-stats.sql) then shows the
backlog and delivery speed, which the request results do not.

Start the stack with the IP limit raised, and a receiver that answers 200 to everything:

```bash
RATE_LIMIT_IP_PER_SECOND=1000000 WEBHOOK_ALLOW_PRIVATE_URLS=true docker-compose up -d
docker run -d --rm --name sink --network webhook-delivery-system_default hashicorp/http-echo -text=ok
```

Run the test, then check the backlog (repeat until nothing is `NEW`):

```bash
docker run --rm -i --network webhook-delivery-system_default -e RECEIVER_URL=http://sink:5678 grafana/k6 run - < test-scripts/load/stress-test.js
docker-compose exec -T postgres psql -U webhook -d webhook_delivery < test-scripts/load/delivery-stats.sql
docker stop sink
```

Leave out `RECEIVER_URL` to test ingestion only. `RATES` and `STEP_SECONDS` change the steps. `TENANTS=10` spreads the
events over 10 tenants with a webhook each (start the stack with `RATE_LIMIT_REGISTER_LIMIT` raised, as signup is limited). Run a short warm-up first (`RATES=100 STEP_SECONDS=15`): in the first seconds after a restart the app is slow, so a cold
run shows a much higher p95. [load/latency-over-time.sql](../../test-scripts/load/latency-over-time.sql) shows the delivery
time in 10-second slices. The test adds many rows to the database.

