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

set -u
BASE_URL=${BASE_URL:-http://localhost:8080}
BLOCK_SECONDS=${BLOCK_SECONDS:-10}
RUN=$(date +%s | tail -c 6)
PASS=0
FAIL=0

status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

check() {
  if [ "$2" = "$3" ]; then
    PASS=$((PASS + 1)); echo "  ok    $1"
  else
    FAIL=$((FAIL + 1)); echo "  FAIL  $1 (expected $3, got $2)"
  fi
}

echo "Waiting for the app"
for _ in $(seq 1 60); do
  [ "$(status "$BASE_URL/actuator/health")" = 200 ] && break
  sleep 2
done

echo "Clearing old rate-limit counters"
docker-compose exec -T redis sh -c "redis-cli --scan --pattern 'ratelimit:*' | xargs -r redis-cli del" > /dev/null

echo "Failed logins: 11 wrong keys, then the IP is blocked"
for i in $(seq 1 11); do
  code=$(status "$BASE_URL/webhooks" -H "X-Tenant-ID: NOBODY" -H "X-API-Key: wrong")
  [ "$i" -le 10 ] && check "wrong key #$i is 401" "$code" 401
done
check "12th request is 429" "$(status "$BASE_URL/webhooks" -H 'X-Tenant-ID: NOBODY' -H 'X-API-Key: wrong')" 429
retry=$(curl -s -D - -o /dev/null "$BASE_URL/webhooks" | grep -i '^retry-after' | tr -d '\r' | awk '{print $2}')
check "429 carries Retry-After" "$([ "${retry:-0}" -gt 0 ] && echo yes || echo no)" yes
check "health check is never limited" "$(status "$BASE_URL/actuator/health")" 200

echo "Failed admin keys: 6 wrong keys, then /admin is blocked"
for i in $(seq 1 6); do
  code=$(status -X POST "$BASE_URL/admin/tenants/NOBODY/rotate-key" -H "X-Admin-Key: wrong")
  [ "$i" -le 5 ] && check "wrong admin key #$i is 401" "$code" 401
done
check "next admin call is 429" "$(status -X POST "$BASE_URL/admin/tenants/NOBODY/rotate-key" -H 'X-Admin-Key: wrong')" 429

echo "POST /tenants: 5 per hour per IP"
for i in $(seq 1 5); do
  code=$(status -X POST "$BASE_URL/tenants" -H 'Content-Type: application/json' -d "{\"name\":\"RL $i\",\"code\":\"RL${RUN}X$i\"}")
  check "registration #$i is 201" "$code" 201
done
check "6th registration is 429" "$(status -X POST "$BASE_URL/tenants" -H 'Content-Type: application/json' -d "{\"name\":\"RL 6\",\"code\":\"RL${RUN}X6\"}")" 429

echo "Blocks expire after ${BLOCK_SECONDS}s"
sleep $((BLOCK_SECONDS + 2))
check "login scope is open again" "$(status "$BASE_URL/webhooks" -H 'X-Tenant-ID: NOBODY' -H 'X-API-Key: wrong')" 401

echo
echo "Passed: $PASS  Failed: $FAIL"
[ "$FAIL" -eq 0 ]
