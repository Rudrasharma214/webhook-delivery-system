#!/usr/bin/env bash
#
# Live test of the per-IP rate limits (failed logins, failed admin keys, POST /tenants, block expiry).
#
# Start the stack with a short block so the expiry check is quick, and default limits:
#   RATE_LIMIT_BLOCK_SECONDS=10 docker-compose up -d
#
# Usage:   test-scripts/rate-limit-test.sh
# Env:     BASE_URL (default http://localhost:8080), BLOCK_SECONDS (must match the stack, default 10)
# Needs:   bash, curl, docker-compose (clears old rate-limit counters from Redis first)
# Exit:    0 if every check passed, 1 otherwise.
# Also writes an HTML report to test-scripts/reports/<date>/ (REPORT_DIR changes the folder).

set -u
source "$(dirname "${BASH_SOURCE[0]}")/lib/report.sh"
BASE_URL=${BASE_URL:-http://localhost:8080}
BLOCK_SECONDS=${BLOCK_SECONDS:-10}
RUN=$(date +%s | tail -c 6)
PASS=0
FAIL=0
report_start rate-limit-test "Rate limit test: per-IP blocks"
report_event meta "Block time (s)" "$BLOCK_SECONDS"
trap 'report_finish $?' EXIT

status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

call() { # METHOD PATH [curl args]: one request; sets STATUS and BODY and remembers the request for the report
  local method=$1 path=$2 out
  shift 2
  report_request "$method" "$path" "$@"
  out=$(curl -s -m 20 -w $'\n%{http_code}' -X "$method" "$BASE_URL$path" "$@")
  STATUS=${out##*$'\n'}
  BODY=${out%$'\n'*}
}

section() { report_event section "$1"; echo "$1"; }

check() { # DESCRIPTION ACTUAL EXPECTED
  if [ "$2" = "$3" ]; then
    PASS=$((PASS + 1)); report_check pass "$1" ""; echo "  ok    $1"
  else
    FAIL=$((FAIL + 1)); report_check fail "$1" "expected $3, got $2"; echo "  FAIL  $1 (expected $3, got $2)"
  fi
}

echo "Waiting for the app"
for _ in $(seq 1 60); do
  [ "$(status "$BASE_URL/actuator/health")" = 200 ] && break
  sleep 2
done

echo "Clearing old rate-limit counters"
docker-compose exec -T redis sh -c "redis-cli --scan --pattern 'ratelimit:*' | xargs -r redis-cli del" > /dev/null

section "Failed logins: 11 wrong keys, then the IP is blocked"
for i in $(seq 1 11); do
  call GET /webhooks -H "X-Tenant-ID: NOBODY" -H "X-API-Key: wrong"
  [ "$i" -le 10 ] && check "wrong key #$i is 401" "$STATUS" 401
done
call GET /webhooks -H 'X-Tenant-ID: NOBODY' -H 'X-API-Key: wrong'
check "12th request is 429" "$STATUS" 429
retry=$(curl -s -D - -o /dev/null "$BASE_URL/webhooks" | grep -i '^retry-after' | tr -d '\r' | awk '{print $2}')
report_context GET /webhooks "" "" 429 "Retry-After: ${retry:-none} seconds"
check "429 carries Retry-After" "$([ "${retry:-0}" -gt 0 ] && echo yes || echo no)" yes
call GET /actuator/health
check "health check is never limited" "$STATUS" 200

section "Failed admin keys: 6 wrong keys, then /admin is blocked"
for i in $(seq 1 6); do
  call POST /admin/tenants/NOBODY/rotate-key -H "X-Admin-Key: wrong"
  [ "$i" -le 5 ] && check "wrong admin key #$i is 401" "$STATUS" 401
done
call POST /admin/tenants/NOBODY/rotate-key -H 'X-Admin-Key: wrong'
check "next admin call is 429" "$STATUS" 429

section "POST /tenants: 5 per hour per IP"
for i in $(seq 1 5); do
  call POST /tenants -H 'Content-Type: application/json' -d "{\"name\":\"RL $i\",\"code\":\"RL${RUN}X$i\"}"
  check "registration #$i is 201" "$STATUS" 201
done
call POST /tenants -H 'Content-Type: application/json' -d "{\"name\":\"RL 6\",\"code\":\"RL${RUN}X6\"}"
check "6th registration is 429" "$STATUS" 429

section "Blocks expire after ${BLOCK_SECONDS}s"
sleep $((BLOCK_SECONDS + 2))
call GET /webhooks -H 'X-Tenant-ID: NOBODY' -H 'X-API-Key: wrong'
check "login scope is open again" "$STATUS" 401

echo
echo "Passed: $PASS  Failed: $FAIL"
[ "$FAIL" -eq 0 ]
