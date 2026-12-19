#!/usr/bin/env bash
#
# Live test of Phase 4: retries with backoff (plus the HMAC signature on a delivered webhook), the DLQ, the already-delivered guard, the event status
# rollup, and a webhook deleted in the middle of its retry chain.
#
# The real delays (1 min, 5 min, 30 min) add up to ~36 minutes, so start the stack with short ones:
#
#   WEBHOOK_ALLOW_PRIVATE_URLS=true WEBHOOK_RETRY_1M_DELAY_MS=5000 WEBHOOK_RETRY_5M_DELAY_MS=10000 WEBHOOK_RETRY_30M_DELAY_MS=15000 \
#     docker-compose -f docker-compose.yaml up -d app
#
# (If you use other values, export the same three variables before running this script.)
#
# What it does
#   Scenario A  one event, two webhooks: GOODHOOK (a free webhook.site endpoint, always 2xx) and BADHOOK
#               (a refused connection). Expect: GOODHOOK 1 row SUCCESS; BADHOOK attempts 1-3 RETRY_SCHEDULED,
#               attempt 4 DLQ; the waits between attempts are at least the configured delays; event status
#               PARTIAL_FAILURE; a message on webhook.dlq.
#   Scenario B  a webhook is deleted after its first failed attempt. Expect: the next retry goes to the DLQ
#               (attempt 2, "inactive or no longer exists") and the event ends FAILED.
#
# Needs: bash, curl, python3. Optional: docker (event status + webhook.dlq checks).
# Env:   BASE_URL (default http://localhost:8080), QUIET=1 (failures only), TIMEOUT (seconds, default 150)
# Exit:  0 if every check passed, 1 otherwise.
# Also writes an HTML report to test-scripts/reports/<date>/ (REPORT_DIR changes the folder).

set -u
source "$(dirname "${BASH_SOURCE[0]}")/lib/report.sh"
BASE_URL=${BASE_URL:-http://localhost:8080}
D1=${WEBHOOK_RETRY_1M_DELAY_MS:-5000}
D2=${WEBHOOK_RETRY_5M_DELAY_MS:-10000}
D3=${WEBHOOK_RETRY_30M_DELAY_MS:-15000}
TIMEOUT=${TIMEOUT:-150}
RUN=$(date +%s | tail -c 6)
PASS=0; FAIL=0; FAILED=(); SECTION=""; STATUS=""; BODY=""
report_start retry-dlq-test "Retry and dead-letter queue test"
report_event meta "Retry delays (ms)" "$D1 / $D2 / $D3"
trap 'report_finish $?' EXIT

req() { # METHOD PATH [curl args]
  local method=$1 path=$2 out; shift 2
  report_request "$method" "$path" "$@"
  out=$(curl -s -m 20 -w $'\n%{http_code}' -X "$method" "$BASE_URL$path" "$@")
  STATUS=${out##*$'\n'}; BODY=${out%$'\n'*}
}
treq() { local m=$1 p=$2; shift 2; req "$m" "$p" -H "X-Tenant-ID: $CODE" -H "X-API-Key: $KEY" "$@"; }
jtreq() { treq "$1" "$2" -H 'Content-Type: application/json' -d "$3"; }
jx() { printf '%s' "$BODY" | python3 -c '
import sys, json, re, datetime
def T(s):
    m = re.match(r"(.*?)(\.\d+)?Z$", s)
    return datetime.datetime.fromisoformat(m.group(1) + "." + (m.group(2) or ".0")[1:].ljust(6, "0")[:6])
try:
    d = json.load(sys.stdin); print(eval(sys.argv[1]))
except Exception as e:
    print("ERR:" + type(e).__name__)' "$1"; }

section() { SECTION=$1; report_event section "$1"; printf '\n\033[1m== %s\033[0m\n' "$1"; }
ok()  { PASS=$((PASS+1)); report_check pass "$1" ""; [ -z "${QUIET:-}" ] && printf '  \033[32m✓\033[0m %s\n' "$1"; return 0; }
bad() { FAIL=$((FAIL+1)); FAILED+=("[$SECTION] $1"); report_check fail "$1" "$2"; printf '  \033[31m✗\033[0m %s\n      %s\n' "$1" "$2"; }
equals() { if [ "$2" = "$3" ]; then ok "$1"; else bad "$1" "expected [$2], got [$3]"; fi; }
json_is() { local r; r=$(jx "$2"); if [ "$r" = "True" ]; then ok "$1"; else bad "$1" "check [$2] gave [$r], body: ${BODY:0:300}"; fi; }

have_docker() { command -v docker >/dev/null 2>&1 && docker ps --format '{{.Names}}' 2>/dev/null | grep -q '^webhook-postgres$'; }
event_status() { docker exec webhook-postgres psql -U webhook -d webhook_delivery -t -A -c "select status from events where id='$1'"; }

# Poll the delivery log of an event until PYTHON_EXPR (over the list `d`) is true; sets BODY.
wait_logs() { # EVENT_ID PYTHON_EXPR
  local deadline=$((SECONDS + TIMEOUT))
  while [ $SECONDS -lt $deadline ]; do
    treq GET "/events/$1/logs"
    [ "$(jx "$2")" = "True" ] && return 0
    sleep 1
  done
  return 1
}
show_logs() { # table of BODY (printed unless QUIET, always added to the report)
  printf '%s' "$BODY" | python3 -c '
import os, sys, json
rows = json.load(sys.stdin)
with open(sys.argv[1], "a") as report:
    report.write("thead\tWebhook\tAttempt\tStatus\tHTTP code\tNext retry\tError\n")
    for r in rows:
        cells = [r["webhookConfigId"][:8], str(r["attemptNumber"]), r["status"], str(r["responseCode"] or ""), str(r["nextRetryAt"] or ""), (r["errorMessage"] or "")[:80]]
        report.write("trow\t" + "\t".join(c.replace("\t", " ").replace("\n", " ") for c in cells) + "\n")
if not os.environ.get("QUIET"):
    for r in rows:
        print("      webhook %s  attempt %d  %-15s code=%s  next=%s  %s" % (r["webhookConfigId"][:8], r["attemptNumber"], r["status"], r["responseCode"], r["nextRetryAt"], (r["errorMessage"] or "")[:60]))' "$REPORT_LOG"
}

# ------------------------------------------------------------------------------------------ setup
section "Setup"
req GET /actuator/health
[ "$STATUS" = 200 ] || { echo "Stack not reachable at $BASE_URL. Aborting."; exit 1; }
CODE="RT$RUN"
req POST /tenants -H 'Content-Type: application/json' -d "{\"name\":\"Retry test\",\"code\":\"$CODE\"}"
KEY=$(jx "d['apiKey']")
equals "tenant $CODE created" 201 "$STATUS"

WH_TOKEN=$(curl -s -m 15 -X POST https://webhook.site/token -H 'Content-Type: application/json' -d '{}' | python3 -c 'import sys,json; print(json.load(sys.stdin)["uuid"])' 2>/dev/null)
if [ -n "$WH_TOKEN" ]; then
  GOOD_URL="https://webhook.site/$WH_TOKEN"
  echo "  receiver for the always-succeeding webhook: $GOOD_URL"
else
  GOOD_URL=""
  report_event note "webhook.site was not reachable, so scenario A ran without the succeeding webhook"
  echo "  - webhook.site not reachable: scenario A runs without the succeeding webhook (event ends FAILED, not PARTIAL_FAILURE)"
fi
BAD_URL="http://localhost:1/hook"   # connection refused inside the container: fails instantly

# ------------------------------------------------------------------------------------------ scenario A
section "A. One event, two webhooks (one succeeds, one always fails)"
if [ -n "$GOOD_URL" ]; then
  jtreq POST /webhooks "{\"code\":\"GOODHOOK\",\"url\":\"$GOOD_URL\",\"eventTypes\":[\"retry.test\"]}"
  equals "GOODHOOK created" 201 "$STATUS"
  GOOD_ID=$(jx "d['id']")
  GOOD_SECRET=$(jx "d['secret']")
fi
jtreq POST /webhooks "{\"code\":\"BADHOOK\",\"url\":\"$BAD_URL\",\"eventTypes\":[\"retry.test\"]}"
equals "BADHOOK created" 201 "$STATUS"
BAD_ID=$(jx "d['id']")

jtreq POST /events '{"eventType":"retry.test","payload":{"n":1}}'
equals "event accepted" 202 "$STATUS"
EVENT_A=$(jx "d['id']")
json_is "event starts PENDING" "d['status']=='PENDING'"

echo "  waiting for the retry chain (expected about $(( (D1 + D2 + D3) / 1000 )) s, timeout ${TIMEOUT} s) ..."
wait_logs "$EVENT_A" "any(r['status']=='DLQ' for r in d)" || bad "BADHOOK reached the DLQ in time" "no DLQ row after ${TIMEOUT}s"
sleep 2
treq GET "/events/$EVENT_A/logs"
show_logs

BAD_ROWS="[r for r in d if r['webhookConfigId']=='$BAD_ID']"
json_is "BADHOOK has exactly 4 attempts" "len($BAD_ROWS)==4"
json_is "BADHOOK attempts are numbered 1,2,3,4" "[r['attemptNumber'] for r in $BAD_ROWS]==[1,2,3,4]"
json_is "attempts 1-3 are RETRY_SCHEDULED, attempt 4 is DLQ" "[r['status'] for r in $BAD_ROWS]==['RETRY_SCHEDULED']*3+['DLQ']"
json_is "retry rows carry next_retry_at; the DLQ row does not" "all(r['nextRetryAt'] for r in $BAD_ROWS[:3]) and $BAD_ROWS[3]['nextRetryAt'] is None"
json_is "failed attempts record the connection error, no HTTP code" "all(r['responseCode'] is None and 'ConnectException' in (r['errorMessage'] or '') for r in $BAD_ROWS)"
json_is "next_retry_at after attempt 1 is ~$((D1 / 1000))s later (delays are the short test values)" \
  "abs((T($BAD_ROWS[0]['nextRetryAt'])-T($BAD_ROWS[0]['createdAt'])).total_seconds()*1000 - $D1) < 2000"
json_is "attempt 2 ran no earlier than the 1st delay after attempt 1 (waited, did not hammer)" \
  "(T($BAD_ROWS[1]['createdAt'])-T($BAD_ROWS[0]['createdAt'])).total_seconds()*1000 >= $D1 - 500"
json_is "attempt 3 ran no earlier than the 2nd delay after attempt 2" \
  "(T($BAD_ROWS[2]['createdAt'])-T($BAD_ROWS[1]['createdAt'])).total_seconds()*1000 >= $D2 - 500"
json_is "attempt 4 ran no earlier than the 3rd delay after attempt 3" \
  "(T($BAD_ROWS[3]['createdAt'])-T($BAD_ROWS[2]['createdAt'])).total_seconds()*1000 >= $D3 - 500"
if [ -n "$GOOD_URL" ]; then
  GOOD_ROWS="[r for r in d if r['webhookConfigId']=='$GOOD_ID']"
  json_is "GOODHOOK has exactly one row: attempt 1 SUCCESS (never re-delivered)" \
    "len($GOOD_ROWS)==1 and $GOOD_ROWS[0]['status']=='SUCCESS' and $GOOD_ROWS[0]['attemptNumber']==1 and $GOOD_ROWS[0]['responseCode']==200"
fi
if [ -n "$GOOD_URL" ]; then
  report_no_request
  signature=$(curl -s -m 15 "https://webhook.site/token/$WH_TOKEN/requests" | python3 -c '
import sys, json, hmac, hashlib
r = json.load(sys.stdin)["data"][0]
headers = {k.lower(): v[0] for k, v in r["headers"].items()}
message = (headers["x-webhook-timestamp"] + "." + r["content"]).encode()
expected = "sha256=" + hmac.new(sys.argv[1].encode(), message, hashlib.sha256).hexdigest()
print("valid" if hmac.compare_digest(expected, headers["x-webhook-signature"]) else "invalid")' "$GOOD_SECRET")
  equals "GOODHOOK received a valid X-Webhook-Signature" valid "$signature"
fi
json_is "log rows are ordered by webhook, then attempt" "[(r['webhookConfigId'], r['attemptNumber']) for r in d]==sorted((r['webhookConfigId'], r['attemptNumber']) for r in d)"

if have_docker; then
  expected=FAILED; [ -n "$GOOD_URL" ] && expected=PARTIAL_FAILURE
  report_no_request
  equals "event status rolled up to $expected" "$expected" "$(event_status "$EVENT_A")"
  dlq=$(docker exec webhook-kafka kafka-console-consumer --bootstrap-server localhost:9092 --topic webhook.dlq \
        --from-beginning --property print.key=true --timeout-ms 8000 2>/dev/null | grep -c "$EVENT_A")
  equals "exactly one message for this event on webhook.dlq" 1 "$dlq"
else
  report_event note "Event status and webhook.dlq checks were skipped: docker or the webhook-postgres container was not available"
  echo "  - skipped event-status and webhook.dlq checks (docker / webhook-postgres not available)"
fi

# ------------------------------------------------------------------------------------------ scenario B
section "B. Webhook deleted while its retry is pending"
jtreq POST /webhooks "{\"code\":\"CHURNHOOK\",\"url\":\"$BAD_URL\",\"eventTypes\":[\"churn.test\"]}"
equals "CHURNHOOK created" 201 "$STATUS"
CHURN_ID=$(jx "d['id']")
jtreq POST /events '{"eventType":"churn.test","payload":{"n":2}}'
EVENT_B=$(jx "d['id']")
wait_logs "$EVENT_B" "any(r['status']=='RETRY_SCHEDULED' for r in d)" || bad "first attempt logged" "nothing logged"
treq DELETE /webhooks/CHURNHOOK
equals "CHURNHOOK deleted right after its first failure" 204 "$STATUS"
echo "  waiting for the retry to notice (about $((D1 / 1000)) s) ..."
wait_logs "$EVENT_B" "any(r['status']=='DLQ' for r in d)" || bad "retry sent to the DLQ in time" "no DLQ row after ${TIMEOUT}s"
sleep 1
treq GET "/events/$EVENT_B/logs"
show_logs
json_is "exactly two rows: attempt 1 RETRY_SCHEDULED, attempt 2 DLQ (no HTTP call was made for attempt 2)" \
  "[(r['attemptNumber'], r['status']) for r in d]==[(1,'RETRY_SCHEDULED'),(2,'DLQ')] and d[1]['responseCode'] is None"
json_is "the DLQ row says why" "'inactive or no longer exists' in d[1]['errorMessage']"
report_no_request
have_docker && equals "event status is FAILED" FAILED "$(event_status "$EVENT_B")"

# ------------------------------------------------------------------------------------------ summary
printf '\n\033[1m== Summary\033[0m\n'
printf '  delays used for the assertions: %s / %s / %s ms\n' "$D1" "$D2" "$D3"
printf '  passed: \033[32m%d\033[0m   failed: \033[31m%d\033[0m\n' "$PASS" "$FAIL"
if [ "$FAIL" -gt 0 ]; then
  printf '\nFailed checks:\n'; printf '  - %s\n' "${FAILED[@]}"
  printf '\nIf the delay checks fail, the stack was probably not started with the short delays (see the top of this file).\n'
  exit 1
fi
exit 0
