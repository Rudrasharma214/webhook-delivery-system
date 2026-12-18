#!/usr/bin/env bash
#
# Requests-per-second test for every API. Fires REQUESTS calls per endpoint with CONCURRENCY parallel
# curls and prints the status codes, throughput (RPS) and latency (p50 / p95 / max) of each.
#
#   POST /tenants   GET /tenants   POST /webhooks   GET /webhooks   GET /webhooks/{code}
#   PUT /webhooks/{code}   DELETE /webhooks/{code}   POST /events   GET /events/{id}/logs
#   POST /admin/tenants/{code}/rotate-key   GET /actuator/health
#
# All calls come from one IP, so the per-IP limits apply. Either start the stack with them raised:
#   RATE_LIMIT_IP_PER_SECOND=100000 RATE_LIMIT_REGISTER_LIMIT=100000 docker-compose up -d
# or run it on the defaults to watch the 100 per second IP wall answer 429 (shown in the codes column).
# (if the IP is already blocked: docker-compose exec redis redis-cli FLUSHALL)
#
# POST /events uses an event type no webhook is subscribed to, so this measures ingestion only and
# causes no outbound deliveries. Each run creates its own tenants (codes are suffixed with a run id).
#
# Usage:   test-scripts/rps-test.sh
# Env:     BASE_URL (default http://localhost:8080), REQUESTS (default 200), CONCURRENCY (default 20),
#          TENANT_REQUESTS (POST /tenants calls, default 30), ADMIN_KEY (default local-admin-key)
# Needs:   bash, curl, python3
# Also writes an HTML report to test-scripts/reports/<date>/ (REPORT_DIR changes the folder).

set -u
source "$(dirname "${BASH_SOURCE[0]}")/lib/report.sh"
BASE_URL=${BASE_URL:-http://localhost:8080}
REQUESTS=${REQUESTS:-200}
CONCURRENCY=${CONCURRENCY:-20}
TENANT_REQUESTS=${TENANT_REQUESTS:-30}
ADMIN_KEY=${ADMIN_KEY:-local-admin-key}
RUN=$(date +%s | tail -c 6)
TMP=$(mktemp -d)
report_start rps-test "Requests per second test: every API"
report_event meta "Requests per API" "$REQUESTS (POST /tenants: $TENANT_REQUESTS)"
report_event meta "Concurrent requests" "$CONCURRENCY"
report_event section "Throughput and latency"
report_event thead "API" "Requests" "Status codes" "RPS" "p50 ms" "p95 ms" "Max ms"
trap 'report_finish $?; rm -rf "$TMP"' EXIT
export BASE_URL ADMIN_KEY

json_field() { python3 -c 'import json,sys; print(json.load(sys.stdin)[sys.argv[1]])' "$1"; }

# One request. Reads LOAD_* variables, replaces @I@ with the request number, prints "<status> <seconds>".
worker() {
  local i=$1 args
  args=(-s -o /dev/null -w '%{http_code} %{time_total}\n' -X "$LOAD_METHOD" "$BASE_URL${LOAD_PATH//@I@/$i}")
  case $LOAD_AUTH in
    tenant) args+=(-H "X-Tenant-ID: $LOAD_TENANT" -H "X-API-Key: $LOAD_KEY") ;;
    admin) args+=(-H "X-Admin-Key: $ADMIN_KEY") ;;
  esac
  [ -n "$LOAD_BODY" ] && args+=(-H 'Content-Type: application/json' -d "${LOAD_BODY//@I@/$i}")
  curl "${args[@]}"
}
export -f worker

printf '%-34s %8s  %-26s %8s %8s %8s %8s\n' API requests "status codes" RPS p50ms p95ms maxms

# load <label> <method> <path> <auth: tenant|admin|none> <tenant code> <api key> <body>
load() {
  export LOAD_METHOD=$2 LOAD_PATH=$3 LOAD_AUTH=$4 LOAD_TENANT=$5 LOAD_KEY=$6 LOAD_BODY=${7:-}
  local total=${LOAD_TOTAL:-$REQUESTS} start end
  start=$(python3 -c 'import time; print(time.time())')
  seq 1 "$total" | xargs -P "$CONCURRENCY" -I{} bash -c 'worker {}' > "$TMP/out"
  end=$(python3 -c 'import time; print(time.time())')
  python3 - "$1" "$total" "$start" "$end" "$TMP/out" "$REPORT_LOG" <<'PY'
import collections, sys
label, total, start, end, path, report_path = sys.argv[1:]
rows = [line.split() for line in open(path) if line.strip()]
codes = collections.Counter(r[0] for r in rows)
ms = sorted(float(r[1]) * 1000 for r in rows)
pick = lambda q: ms[min(len(ms) - 1, int(len(ms) * q))] if ms else 0
rps = int(total) / max(float(end) - float(start), 0.001)
shown = " ".join(f"{c}x{n}" for c, n in sorted(codes.items()))
print(f"{label:<34} {total:>8}  {shown:<26} {rps:>8.1f} {pick(0.5):>8.1f} {pick(0.95):>8.1f} {ms[-1] if ms else 0:>8.1f}")
cells = [label, total, shown, f"{rps:.1f}", f"{pick(0.5):.1f}", f"{pick(0.95):.1f}", f"{ms[-1] if ms else 0:.1f}"]
with open(report_path, "a") as report:
    report.write("trow\t" + "\t".join(cells) + "\n")
PY
}

echo "Setting up two tenants and one event" >&2
LOADER="LOAD${RUN}"
ROTATOR="ROTA${RUN}"
LOADER_KEY=$(curl -s -X POST "$BASE_URL/tenants" -H 'Content-Type: application/json' -d "{\"name\":\"Load\",\"code\":\"$LOADER\"}" | json_field apiKey) || { echo "setup failed: cannot register tenant (is the IP blocked or the stack down?)" >&2; exit 1; }
curl -s -X POST "$BASE_URL/tenants" -H 'Content-Type: application/json' -d "{\"name\":\"Rotate\",\"code\":\"$ROTATOR\"}" > /dev/null
curl -s -X POST "$BASE_URL/webhooks" -H "X-Tenant-ID: $LOADER" -H "X-API-Key: $LOADER_KEY" -H 'Content-Type: application/json' \
  -d '{"code":"LOADHOOK","url":"https://load.example.com/hook","eventTypes":["load.subscribed"]}' > /dev/null
EVENT_ID=$(curl -s -X POST "$BASE_URL/events" -H "X-Tenant-ID: $LOADER" -H "X-API-Key: $LOADER_KEY" -H 'Content-Type: application/json' \
  -d '{"eventType":"load.unsubscribed","payload":{"n":0}}' | json_field id) || { echo "setup failed: cannot ingest event" >&2; exit 1; }
echo >&2

BODY_HOOK="{\"code\":\"LH${RUN}X@I@\",\"url\":\"https://load.example.com/@I@\",\"eventTypes\":[\"load.subscribed\"]}"
BODY_PUT='{"url":"https://load.example.com/updated","eventTypes":["load.subscribed"],"active":true}'

LOAD_TOTAL=$TENANT_REQUESTS load "POST /tenants" POST /tenants none "" "" "{\"name\":\"T @I@\",\"code\":\"LT${RUN}X@I@\"}"
load "GET /tenants" GET /tenants tenant "$LOADER" "$LOADER_KEY"
load "POST /webhooks" POST /webhooks tenant "$LOADER" "$LOADER_KEY" "$BODY_HOOK"
load "GET /webhooks" GET /webhooks tenant "$LOADER" "$LOADER_KEY"
load "GET /webhooks/{code}" GET "/webhooks/LH${RUN}X@I@" tenant "$LOADER" "$LOADER_KEY"
load "PUT /webhooks/{code}" PUT "/webhooks/LH${RUN}X@I@" tenant "$LOADER" "$LOADER_KEY" "$BODY_PUT"
load "DELETE /webhooks/{code}" DELETE "/webhooks/LH${RUN}X@I@" tenant "$LOADER" "$LOADER_KEY"
load "POST /events" POST /events tenant "$LOADER" "$LOADER_KEY" '{"eventType":"load.unsubscribed","payload":{"n":@I@}}'
load "GET /events/{id}/logs" GET "/events/$EVENT_ID/logs" tenant "$LOADER" "$LOADER_KEY"
load "POST /admin/.../rotate-key" POST "/admin/tenants/$ROTATOR/rotate-key" admin "" ""
load "GET /actuator/health" GET /actuator/health none "" ""
