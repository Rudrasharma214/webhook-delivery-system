#!/usr/bin/env bash
#
# End-to-end API tests for the tenant and webhook endpoints against a running stack.
#
#   POST   /tenants                 register tenant
#   GET    /tenants                 get authenticated tenant
#   POST   /webhooks                create webhook
#   GET    /webhooks                list webhooks
#   GET    /webhooks/{code}         get webhook
#   PUT    /webhooks/{code}         update webhook
#   DELETE /webhooks/{code}         delete webhook (soft)
#   POST   /admin/tenants/{code}/rotate-key   admin: new API key for a tenant
#
# 10 tenants are created per run (codes are suffixed with a run id, so the script can be re-run
# without a database reset). Needs: bash, curl, python3. Optional: docker (soft-delete DB check).
#
# The script sends many wrong keys and registers many tenants from one IP, so start the stack with
# the per-IP rate limits raised:
#   RATE_LIMIT_IP_PER_SECOND=100000 RATE_LIMIT_LOGIN_FAILURES=100000 RATE_LIMIT_ADMIN_FAILURES=100000 RATE_LIMIT_REGISTER_LIMIT=100000 docker-compose up -d
# (if the IP is already blocked: docker-compose exec redis redis-cli FLUSHALL)
#
# Usage:   test-scripts/api-tests.sh
# Env:     BASE_URL (default http://localhost:8080), QUIET=1 (print failures only),
#          ADMIN_KEY (default local-admin-key, must match the stack's ADMIN_API_KEY)
# Exit:    0 if every check passed, 1 otherwise.

set -u
BASE_URL=${BASE_URL:-http://localhost:8080}
RUN=$(date +%s | tail -c 6)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

PASS=0
FAIL=0
FAILED=()
SECTION=""
STATUS=""
BODY=""
declare -a CODE KEY TID

# ---------------------------------------------------------------------------------- helpers

req() { # METHOD PATH [curl args...]  ->  sets STATUS, BODY
  local method=$1 path=$2 out
  shift 2
  out=$(curl -s -m 20 -w $'\n%{http_code}' -X "$method" "$BASE_URL$path" "$@")
  STATUS=${out##*$'\n'}
  BODY=${out%$'\n'*}
}

jcall() {  # METHOD PATH JSON            (no auth headers)
  req "$1" "$2" -H 'Content-Type: application/json' -d "$3"
}
tcall() {  # TENANT METHOD PATH [args]   (auth headers of tenant N)
  local i=$1 m=$2 p=$3
  shift 3
  req "$m" "$p" -H "X-Tenant-ID: ${CODE[$i]}" -H "X-API-Key: ${KEY[$i]}" "$@"
}
jtcall() { # TENANT METHOD PATH JSON      (auth headers + JSON body)
  tcall "$1" "$2" "$3" -H 'Content-Type: application/json' -d "$4"
}

jx() { # python expression over the parsed BODY as `d`; prints the result
  printf '%s' "$BODY" | python3 -c '
import sys, json, re, datetime
def T(s):  # ISO-8601 with Z and variable fraction -> datetime
    m = re.match(r"(.*?)(\.\d+)?Z$", s)
    return datetime.datetime.fromisoformat(m.group(1) + "." + (m.group(2) or ".0")[1:].ljust(6, "0")[:6])
try:
    d = json.load(sys.stdin)
    print(eval(sys.argv[1]))
except Exception as e:
    print("ERR:" + type(e).__name__)' "$1"
}

section() { SECTION=$1; printf '\n\033[1m== %s\033[0m\n' "$1"; }
ok()  { PASS=$((PASS + 1)); [ -z "${QUIET:-}" ] && printf '  \033[32m✓\033[0m %s\n' "$1"; return 0; }
bad() { FAIL=$((FAIL + 1)); FAILED+=("[$SECTION] $1"); printf '  \033[31m✗\033[0m %s\n      %s\n' "$1" "$2"; }

status_is() { # DESC EXPECTED_STATUS
  if [ "$STATUS" = "$2" ]; then ok "$1  [$2]"; else bad "$1" "expected HTTP $2, got $STATUS, body: ${BODY:0:220}"; fi
}
json_is() { # DESC PYTHON_EXPR (must evaluate to True)
  local r
  r=$(jx "$2")
  if [ "$r" = "True" ]; then ok "$1"; else bad "$1" "check [$2] gave [$r], body: ${BODY:0:220}"; fi
}
equals() { # DESC EXPECTED ACTUAL
  if [ "$2" = "$3" ]; then ok "$1"; else bad "$1" "expected [$2], got [$3]"; fi
}

# 401 body must carry the message; 4xx problem bodies must be JSON with a detail
unauthorized() { # DESC
  status_is "$1" 401
  json_is "$1 -> message names both headers" "'X-Tenant-ID' in d['detail'] and 'X-API-Key' in d['detail']"
}

# ---------------------------------------------------------------------------------- 0. health

section "0. Stack is up"
req GET /actuator/health
status_is "health endpoint reachable" 200
json_is "health status is UP" "d['status']=='UP'"
if [ "$STATUS" != "200" ]; then
  echo "Stack is not reachable at $BASE_URL - start it first. Aborting."
  exit 1
fi

# ---------------------------------------------------------------------------------- 1. POST /tenants

section "1. POST /tenants - create 10 tenants"
for i in $(seq 1 10); do
  CODE[$i]=$(printf 'T%02dR%s' "$i" "$RUN")
  jcall POST /tenants "{\"name\":\"Tenant $i\",\"code\":\"${CODE[$i]}\"}"
  status_is "create tenant $i (${CODE[$i]})" 201
  KEY[$i]=$(jx "d['apiKey']")
  TID[$i]=$(jx "d['id']")
  json_is "tenant $i body: code echoed, whk_ key, id + createdAt present" \
    "d['code']=='${CODE[$i]}' and d['name']=='Tenant $i' and d['apiKey'].startswith('whk_') and 'id' in d and 'createdAt' in d"
done

distinct_keys=$(for i in $(seq 1 10); do echo "${KEY[$i]}"; done | sort -u | wc -l | tr -d ' ')
equals "all 10 API keys are distinct" 10 "$distinct_keys"
distinct_ids=$(for i in $(seq 1 10); do echo "${TID[$i]}"; done | sort -u | wc -l | tr -d ' ')
equals "all 10 tenant ids are distinct" 10 "$distinct_ids"

section "1b. POST /tenants - failures"
jcall POST /tenants "{\"name\":\"Other\",\"code\":\"${CODE[1]}\"}"
status_is "duplicate code is rejected" 409
json_is "409 message names the code" "'${CODE[1]}' in d['detail'] and 'taken' in d['detail']"
jcall POST /tenants "{\"name\":\"Tenant 1\",\"code\":\"SAMENAME$RUN\"}"
status_is "same NAME with a different code is allowed (names are not unique)" 201

for bad_code in 'acme' 'AB' 'HAS SPACE' 'HAS.DOT' 'SLASH/X' 'ÜMLAUT' ''; do
  jcall POST /tenants "{\"name\":\"X\",\"code\":\"$bad_code\"}"
  status_is "invalid code [$bad_code] -> 400" 400
done
long_code=$(python3 -c "print('A'*65)")
jcall POST /tenants "{\"name\":\"X\",\"code\":\"$long_code\"}"
status_is "65-char code -> 400" 400
max_code=$(python3 -c "print(('B'*64)[:64-len('$RUN')]+'$RUN')")
jcall POST /tenants "{\"name\":\"Max code\",\"code\":\"$max_code\"}"
status_is "64-char code is accepted (boundary)" 201

jcall POST /tenants "{\"code\":\"NONAME$RUN\"}"
status_is "missing name -> 400" 400
json_is "400 lists the field" "any(e.startswith('name') for e in d['errors'])"
jcall POST /tenants '{"name":"X"}'
status_is "missing code -> 400" 400
jcall POST /tenants '{}'
status_is "empty object -> 400" 400
json_is "400 lists both fields" "len(d['errors'])==2"
jcall POST /tenants "{\"name\":\"   \",\"code\":\"BLANK$RUN\"}"
status_is "blank name -> 400" 400
long_name=$(python3 -c "print('n'*256)")
jcall POST /tenants "{\"name\":\"$long_name\",\"code\":\"LONGNAME$RUN\"}"
status_is "256-char name -> 400" 400
ok_name=$(python3 -c "print('n'*255)")
jcall POST /tenants "{\"name\":\"$ok_name\",\"code\":\"OKNAME$RUN\"}"
status_is "255-char name is accepted (boundary)" 201
jcall POST /tenants "{\"name\":\"Ünïcödé 日本語\",\"code\":\"UNICODE$RUN\"}"
status_is "unicode name is accepted" 201
jcall POST /tenants '{"name":"broken json'
status_is "malformed JSON -> 400" 400
req POST /tenants -H 'Content-Type: application/json'
status_is "no body -> 400" 400
req POST /tenants -d 'name=X&code=FORMCODE'
status_is "form-encoded body -> 415" 415
jcall POST /tenants "{\"name\":\"X\",\"code\":null}"
status_is "null code -> 400" 400
jcall POST /tenants '{"name":"X","code":{"a":1}}'
status_is "object instead of a string code -> 400" 400
jcall POST /tenants '{"name":["X"],"code":"ARRAYNAME"}'
status_is "array instead of a string name -> 400" 400
req PUT /tenants -H 'Content-Type: application/json' -d '{}' -H "X-Tenant-ID: ${CODE[1]}" -H "X-API-Key: ${KEY[1]}"
status_is "PUT /tenants is not allowed" 405

# ---------------------------------------------------------------------------------- 2. GET /tenants

section "2. GET /tenants - each tenant sees only itself"
for i in $(seq 1 10); do
  tcall "$i" GET /tenants
  status_is "tenant $i reads itself" 200
  json_is "tenant $i: own id/code/name, and no apiKey leaked" \
    "d['id']=='${TID[$i]}' and d['code']=='${CODE[$i]}' and d['name']=='Tenant $i' and 'apiKey' not in d"
done

section "2b. GET /tenants - authentication failures"
req GET /tenants
unauthorized "no headers"
req GET /tenants -H "X-API-Key: ${KEY[1]}"
unauthorized "key without tenant code"
req GET /tenants -H "X-Tenant-ID: ${CODE[1]}"
unauthorized "tenant code without key"
req GET /tenants -H "X-Tenant-ID: ${CODE[1]}" -H "X-API-Key: whk_wrong"
unauthorized "wrong key"
req GET /tenants -H "X-Tenant-ID: ${CODE[1]}" -H "X-API-Key: ${KEY[2]}"
unauthorized "tenant 1 code with tenant 2 key"
req GET /tenants -H "X-Tenant-ID: ${CODE[2]}" -H "X-API-Key: ${KEY[1]}"
unauthorized "tenant 2 code with tenant 1 key"
req GET /tenants -H "X-Tenant-ID: NOSUCH$RUN" -H "X-API-Key: ${KEY[1]}"
unauthorized "unknown tenant code"
req GET /tenants -H "X-Tenant-ID: $(echo "${CODE[1]}" | tr 'A-Z' 'a-z')" -H "X-API-Key: ${KEY[1]}"
unauthorized "lowercase tenant code (codes are case-sensitive)"
req GET /tenants -H "X-Tenant-ID: ${CODE[1]}" -H "X-API-Key: ${KEY[1]}x"
unauthorized "key with an extra character"
req GET /tenants -H "X-Tenant-ID: ${CODE[1]}" -H "X-API-Key: "
unauthorized "empty key header"
req GET /tenants -H "X-Tenant-ID: ${CODE[1]}" -H "X-API-Key: ${KEY[1]}" -H "X-Other: 1"
status_is "extra unrelated headers are ignored" 200
tcall 1 DELETE /tenants
status_is "DELETE /tenants is not allowed" 405
# Tenant id (UUID) is not a valid X-Tenant-ID: only the code is.
req GET /tenants -H "X-Tenant-ID: ${TID[1]}" -H "X-API-Key: ${KEY[1]}"
unauthorized "internal UUID instead of code in X-Tenant-ID"

# ---------------------------------------------------------------------------------- 3. POST /webhooks

section "3. POST /webhooks - tenants 1-9 each create PAYMENTS and ORDERS (same codes across tenants)"
: > "$TMP/secrets"
for i in $(seq 1 9); do
  jtcall "$i" POST /webhooks "{\"code\":\"PAYMENTS\",\"url\":\"https://t$i.example.com/payments\",\"eventTypes\":[\"payment.success\",\"payment.success\",\"payment.failed\"]}"
  status_is "tenant $i creates PAYMENTS (same code as the other tenants)" 201
  json_is "tenant $i PAYMENTS: whsec_ secret, active, event types de-duplicated" \
    "d['code']=='PAYMENTS' and d['secret'].startswith('whsec_') and d['active'] is True and d['eventTypes']==['payment.success','payment.failed'] and d['url']=='https://t$i.example.com/payments' and d['updatedAt']==d['createdAt']"
  jx "d['secret']" >> "$TMP/secrets"
  jtcall "$i" POST /webhooks "{\"code\":\"ORDERS\",\"url\":\"https://t$i.example.com/orders\",\"eventTypes\":[\"order.created\"]}"
  status_is "tenant $i creates ORDERS" 201
  jx "d['secret']" >> "$TMP/secrets"
done
jtcall 5 POST /webhooks '{"code":"ONLYFIVE","url":"https://t5.example.com/only","eventTypes":["x.y"]}'
status_is "tenant 5 creates a third webhook ONLYFIVE (unique to tenant 5)" 201
jx "d['secret']" >> "$TMP/secrets"
equals "all 19 signing secrets are distinct" 19 "$(sort -u "$TMP/secrets" | wc -l | tr -d ' ')"

section "3b. POST /webhooks - failures"
jtcall 1 POST /webhooks '{"code":"PAYMENTS","url":"https://other.example.com","eventTypes":["a.b"]}'
status_is "duplicate code inside the same tenant" 409
json_is "409 message names the code" "'PAYMENTS' in d['detail']"
jtcall 1 POST /webhooks '{"code":"payments","url":"https://x.io","eventTypes":["a"]}'
status_is "lowercase code -> 400" 400
for bad_code in 'AB' 'HAS SPACE' 'A/B' ''; do
  jtcall 1 POST /webhooks "{\"code\":\"$bad_code\",\"url\":\"https://x.io\",\"eventTypes\":[\"a\"]}"
  status_is "invalid webhook code [$bad_code] -> 400" 400
done
jtcall 1 POST /webhooks '{"url":"https://x.io","eventTypes":["a"]}'
status_is "missing code -> 400" 400
for bad_url in 'ftp://x.io/hook' 'x.io/hook' 'not a url' '' 'javascript:alert(1)' 'http://'; do
  jtcall 1 POST /webhooks "{\"code\":\"BADURL\",\"url\":\"$bad_url\",\"eventTypes\":[\"a\"]}"
  status_is "invalid url [$bad_url] -> 400" 400
done
jtcall 1 POST /webhooks '{"code":"NOURL","eventTypes":["a"]}'
status_is "missing url -> 400" 400
jtcall 1 POST /webhooks '{"code":"NOEVENTS","url":"https://x.io"}'
status_is "missing eventTypes -> 400" 400
jtcall 1 POST /webhooks '{"code":"NOEVENTS","url":"https://x.io","eventTypes":[]}'
status_is "empty eventTypes -> 400" 400
jtcall 1 POST /webhooks '{"code":"BLANKTYPE","url":"https://x.io","eventTypes":[""]}'
status_is "blank event type -> 400" 400
jtcall 1 POST /webhooks '{"code":"NULLTYPE","url":"https://x.io","eventTypes":[null]}'
status_is "null event type -> 400" 400
jtcall 1 POST /webhooks '{"code":"BADJSON","url":'
status_is "malformed JSON -> 400" 400
jtcall 1 POST /webhooks '{}'
status_is "empty object -> 400" 400
json_is "400 lists code, url and eventTypes" "len(d['errors'])>=3"
jtcall 1 POST /webhooks '{"code":"HTTPOK","url":"http://insecure.example.com/hook","eventTypes":["a.b"]}'
status_is "plain http url is allowed" 201
jtcall 1 POST /webhooks '{"code":"LOCALHOST","url":"http://localhost:9/hook","eventTypes":["a.b"]}'
status_is "localhost url is allowed (accepted at registration)" 201
req POST /webhooks -H 'Content-Type: application/json' -d '{"code":"NOAUTH","url":"https://x.io","eventTypes":["a"]}'
unauthorized "create without headers"
req POST /webhooks -H "X-Tenant-ID: ${CODE[1]}" -H "X-API-Key: ${KEY[2]}" -H 'Content-Type: application/json' -d '{"code":"NOAUTH","url":"https://x.io","eventTypes":["a"]}'
unauthorized "create with another tenant's key"
tcall 1 POST /webhooks -d 'code=X'
status_is "form-encoded body -> 415" 415
tcall 1 DELETE /webhooks
status_is "DELETE on the collection is not allowed" 405
tcall 1 PATCH /webhooks/PAYMENTS
status_is "PATCH is not supported" 405
tcall 1 POST /webhooks/PAYMENTS
status_is "POST on a single webhook is not allowed" 405

# ---------------------------------------------------------------------------------- 4. GET /webhooks

section "4. GET /webhooks - every tenant sees only its own"
for i in $(seq 1 9); do
  expected=2
  [ "$i" = 1 ] && expected=4   # PAYMENTS, ORDERS, HTTPOK, LOCALHOST
  [ "$i" = 5 ] && expected=3
  tcall "$i" GET /webhooks
  status_is "tenant $i lists webhooks" 200
  json_is "tenant $i sees $expected webhooks, all with its own host, none with a secret" \
    "len(d)==$expected and all(('t$i.example.com' in w['url']) or '$i'=='1' for w in d) and all('secret' not in w for w in d)"
  if [ "$i" != 1 ]; then
    json_is "tenant $i: oldest first (PAYMENTS before ORDERS)" "[w['code'] for w in d][:2]==['PAYMENTS','ORDERS']"
  fi
done
tcall 10 GET /webhooks
status_is "tenant 10 (no webhooks) lists" 200
json_is "tenant 10 gets an empty array" "d==[]"
req GET /webhooks
unauthorized "list without headers"
req GET /webhooks -H "X-Tenant-ID: ${CODE[1]}" -H "X-API-Key: ${KEY[3]}"
unauthorized "list with another tenant's key"

# ---------------------------------------------------------------------------------- 5. GET /webhooks/{code}

section "5. GET /webhooks/{code}"
for i in $(seq 1 9); do
  tcall "$i" GET /webhooks/PAYMENTS
  status_is "tenant $i gets PAYMENTS" 200
  json_is "tenant $i gets ITS OWN PAYMENTS (url is t$i), no secret" \
    "d['url']=='https://t$i.example.com/payments' and d['code']=='PAYMENTS' and 'secret' not in d and d['active'] is True"
done
tcall 10 GET /webhooks/PAYMENTS
status_is "tenant 10 has no PAYMENTS" 404
json_is "404 message names the code" "'PAYMENTS' in d['detail']"
tcall 1 GET /webhooks/ONLYFIVE
status_is "tenant 1 cannot read tenant 5's ONLYFIVE" 404
tcall 5 GET /webhooks/ONLYFIVE
status_is "tenant 5 reads its own ONLYFIVE" 200
tcall 1 GET /webhooks/NOSUCHCODE
status_is "unknown code" 404
tcall 1 GET /webhooks/payments
status_is "codes are case-sensitive: lowercase -> 404" 404
req GET /webhooks/PAYMENTS
unauthorized "get without headers"
# a webhook's internal UUID must not be usable as its identifier
tcall 1 GET /webhooks
internal_id=$(jx "d[0]['id']")
tcall 1 GET "/webhooks/$internal_id"
status_is "internal UUID is not an identifier" 404
tcall 2 GET "/webhooks/$internal_id"
status_is "another tenant cannot use tenant 1's webhook UUID either" 404

# ---------------------------------------------------------------------------------- 6. PUT /webhooks/{code}

section "6. PUT /webhooks/{code}"
jtcall 2 PUT /webhooks/PAYMENTS '{"url":"https://t2.example.com/payments-v2","eventTypes":["payment.refunded"],"active":false}'
status_is "tenant 2 updates PAYMENTS (url, event types, deactivate)" 200
json_is "response reflects the update, code unchanged, no secret" \
  "d['code']=='PAYMENTS' and d['url']=='https://t2.example.com/payments-v2' and d['eventTypes']==['payment.refunded'] and d['active'] is False and 'secret' not in d and T(d['updatedAt'])>T(d['createdAt'])"
tcall 2 GET /webhooks/PAYMENTS
json_is "update persisted, and updatedAt moved past createdAt" "d['url'].endswith('payments-v2') and d['active'] is False and T(d['updatedAt'])>T(d['createdAt'])"
tcall 2 GET /webhooks/ORDERS
json_is "tenant 2's other webhook untouched (updatedAt still equals createdAt)" "d['url']=='https://t2.example.com/orders' and d['active'] is True and d['updatedAt']==d['createdAt']"
for i in 1 3 4 5 9; do
  tcall "$i" GET /webhooks/PAYMENTS
  json_is "ISOLATION: tenant $i's PAYMENTS unchanged by tenant 2's update" \
    "d['url']=='https://t$i.example.com/payments' and d['active'] is True and d['updatedAt']==d['createdAt']"
done
jtcall 2 PUT /webhooks/PAYMENTS '{"url":"https://t2.example.com/payments-v2","eventTypes":["payment.refunded"],"active":false}'
status_is "same PUT twice (idempotent)" 200
jtcall 2 PUT /webhooks/PAYMENTS '{"url":"https://t2.example.com/payments","eventTypes":["payment.success"],"active":true,"code":"HACKED","secret":"whsec_x","id":"00000000-0000-0000-0000-000000000000"}'
status_is "reactivate; extra fields (code/secret/id) in the body are ignored" 200
json_is "code and id not changed by the body" "d['code']=='PAYMENTS' and d['id']!='00000000-0000-0000-0000-000000000000' and d['active'] is True"
tcall 2 GET /webhooks/HACKED
status_is "no webhook HACKED was created by the PUT" 404

jtcall 1 PUT /webhooks/ONLYFIVE '{"url":"https://evil.example.com","eventTypes":["a"],"active":true}'
status_is "tenant 1 cannot update tenant 5's ONLYFIVE" 404
tcall 5 GET /webhooks/ONLYFIVE
json_is "ISOLATION: ONLYFIVE not modified by the foreign PUT" "d['url']=='https://t5.example.com/only'"
jtcall 10 PUT /webhooks/PAYMENTS '{"url":"https://x.io","eventTypes":["a"],"active":true}'
status_is "tenant 10 (no webhooks) cannot update PAYMENTS" 404
jtcall 1 PUT /webhooks/NOSUCHCODE '{"url":"https://x.io","eventTypes":["a"],"active":true}'
status_is "unknown code" 404
jtcall 1 PUT /webhooks/PAYMENTS '{"url":"https://x.io","eventTypes":["a"]}'
status_is "missing active -> 400" 400
json_is "400 names the field" "any(e.startswith('active') for e in d['errors'])"
jtcall 1 PUT /webhooks/PAYMENTS '{"url":"https://x.io","eventTypes":["a"],"active":"yes"}'
status_is "non-boolean active -> 400" 400
jtcall 1 PUT /webhooks/PAYMENTS '{"url":"https://x.io","eventTypes":[],"active":true}'
status_is "empty eventTypes -> 400" 400
jtcall 1 PUT /webhooks/PAYMENTS '{"url":"ftp://x.io","eventTypes":["a"],"active":true}'
status_is "bad url -> 400" 400
jtcall 1 PUT /webhooks/PAYMENTS '{"eventTypes":["a"],"active":true}'
status_is "missing url -> 400" 400
jtcall 1 PUT /webhooks/PAYMENTS '{broken'
status_is "malformed JSON -> 400" 400
tcall 1 GET /webhooks/PAYMENTS
json_is "failed PUTs changed nothing (updatedAt untouched too)" "d['url']=='https://t1.example.com/payments' and d['active'] is True and d['updatedAt']==d['createdAt']"
req PUT /webhooks/PAYMENTS -H 'Content-Type: application/json' -d '{"url":"https://x.io","eventTypes":["a"],"active":true}'
unauthorized "update without headers"

# ---------------------------------------------------------------------------------- 7. DELETE /webhooks/{code}

section "7. DELETE /webhooks/{code}"
tcall 3 GET /webhooks/PAYMENTS
old_id=$(jx "d['id']")
tcall 3 DELETE /webhooks/PAYMENTS
status_is "tenant 3 deletes PAYMENTS" 204
equals "204 has an empty body" "" "$BODY"
tcall 3 GET /webhooks/PAYMENTS
status_is "deleted webhook is gone from GET" 404
tcall 3 GET /webhooks
json_is "deleted webhook is gone from the list; ORDERS remains" "[w['code'] for w in d]==['ORDERS']"
for i in 1 2 4 5 9; do
  tcall "$i" GET /webhooks/PAYMENTS
  status_is "ISOLATION: tenant $i still has its PAYMENTS after tenant 3's delete" 200
done
tcall 3 DELETE /webhooks/PAYMENTS
status_is "deleting again" 404
jtcall 3 PUT /webhooks/PAYMENTS '{"url":"https://x.io","eventTypes":["a"],"active":true}'
status_is "cannot update a deleted webhook" 404
tcall 4 DELETE /webhooks/ONLYFIVE
status_is "tenant 4 cannot delete tenant 5's ONLYFIVE" 404
tcall 5 GET /webhooks/ONLYFIVE
status_is "ISOLATION: ONLYFIVE survived the foreign delete" 200
tcall 10 DELETE /webhooks/PAYMENTS
status_is "tenant 10 (no webhooks) cannot delete" 404
tcall 1 DELETE /webhooks/NOSUCHCODE
status_is "unknown code" 404
req DELETE /webhooks/ORDERS
unauthorized "delete without headers"
tcall 3 GET /webhooks/ORDERS
status_is "tenant 3's ORDERS was not affected" 200

jtcall 3 POST /webhooks '{"code":"PAYMENTS","url":"https://t3.example.com/payments-reborn","eventTypes":["payment.success"]}'
status_is "the deleted code can be reused" 201
json_is "re-created webhook is a new row with its own secret" "d['id']!='$old_id' and d['url'].endswith('reborn') and d['secret'].startswith('whsec_')"
tcall 3 GET /webhooks
json_is "list shows ORDERS and the new PAYMENTS" "sorted(w['code'] for w in d)==['ORDERS','PAYMENTS']"
tcall 3 DELETE /webhooks/PAYMENTS
status_is "delete the re-created one" 204
jtcall 3 POST /webhooks '{"code":"PAYMENTS","url":"https://t3.example.com/third","eventTypes":["payment.success"]}'
status_is "reuse the code a second time" 201

if command -v docker >/dev/null 2>&1 && docker ps --format '{{.Names}}' 2>/dev/null | grep -q '^webhook-postgres$'; then
  rows=$(docker exec webhook-postgres psql -U webhook -d webhook_delivery -t -A \
    -c "select count(*) || '/' || count(deleted_at) from webhook_configs where tenant_id='${TID[3]}' and code='PAYMENTS'")
  equals "DB: tenant 3 has 3 PAYMENTS rows, 2 of them soft-deleted (history kept)" "3/2" "$rows"
  stamps=$(docker exec webhook-postgres psql -U webhook -d webhook_delivery -t -A \
    -c "select count(*) from webhook_configs where tenant_id='${TID[3]}' and code='PAYMENTS' and deleted_at is not null and updated_at = deleted_at")
  equals "DB: deleting a webhook also stamps updated_at" 2 "$stamps"
else
  echo "  - skipped DB soft-delete check (docker / webhook-postgres not available)"
fi

# ---------------------------------------------------------------------------------- 8. concurrency

section "8. Concurrency - 10 simultaneous creates with the same code"
for n in $(seq 1 10); do
  curl -s -o /dev/null -w '%{http_code}\n' -X POST "$BASE_URL/tenants" -H 'Content-Type: application/json' \
    -d "{\"name\":\"Race $n\",\"code\":\"RACE$RUN\"}" > "$TMP/t$n" &
done
wait
created=$(cat "$TMP"/t* | grep -c '^201$'); conflicts=$(cat "$TMP"/t* | grep -c '^409$')
equals "tenants: exactly one 201" 1 "$created"
equals "tenants: the other nine are 409 (no 500s)" 9 "$conflicts"
rm -f "$TMP"/t*

for n in $(seq 1 10); do
  curl -s -o /dev/null -w '%{http_code}\n' -X POST "$BASE_URL/webhooks" -H 'Content-Type: application/json' \
    -H "X-Tenant-ID: ${CODE[6]}" -H "X-API-Key: ${KEY[6]}" \
    -d '{"code":"RACEHOOK","url":"https://race.example.com","eventTypes":["a.b"]}' > "$TMP/w$n" &
done
wait
created=$(cat "$TMP"/w* | grep -c '^201$'); conflicts=$(cat "$TMP"/w* | grep -c '^409$')
equals "webhooks: exactly one 201" 1 "$created"
equals "webhooks: the other nine are 409 (no 500s)" 9 "$conflicts"
tcall 6 GET /webhooks
json_is "tenant 6 has exactly one RACEHOOK" "[w['code'] for w in d].count('RACEHOOK')==1"

for n in $(seq 1 10); do
  curl -s -o /dev/null -w '%{http_code}\n' -X POST "$BASE_URL/webhooks" -H 'Content-Type: application/json' \
    -H "X-Tenant-ID: ${CODE[$n]}" -H "X-API-Key: ${KEY[$n]}" \
    -d '{"code":"PARALLEL","url":"https://parallel.example.com","eventTypes":["a.b"]}' > "$TMP/p$n" &
done
wait
equals "10 tenants create the SAME code in parallel: all ten succeed (per-tenant uniqueness)" 10 "$(cat "$TMP"/p* | grep -c '^201$')"

# ---------------------------------------------------------------------------------- 9. CORS

section "9. CORS (all endpoints)"
pre=$(curl -s -i -X OPTIONS "$BASE_URL/webhooks" -H 'Origin: https://editor.swagger.io' \
  -H 'Access-Control-Request-Method: POST' -H 'Access-Control-Request-Headers: x-api-key,x-tenant-id,content-type')
echo "$pre" | head -1 | grep -q ' 200' && ok "preflight from editor.swagger.io is accepted (no API key needed)" || bad "preflight accepted" "$(echo "$pre" | head -1)"
echo "$pre" | grep -qi '^access-control-allow-origin: https://editor.swagger.io' && ok "allow-origin header echoes the origin" || bad "allow-origin header" "$pre"
echo "$pre" | grep -i '^access-control-allow-headers' | grep -qi 'x-api-key' && ok "allow-headers includes x-api-key" || bad "allow-headers includes x-api-key" "$pre"
evil=$(curl -s -i -X OPTIONS "$BASE_URL/webhooks" -H 'Origin: https://evil.example.com' -H 'Access-Control-Request-Method: POST')
echo "$evil" | head -1 | grep -q ' 403' && ok "preflight from a non-allowed origin is rejected (403)" || bad "evil origin rejected" "$(echo "$evil" | head -1)"
unauth=$(curl -s -i "$BASE_URL/tenants" -H 'Origin: https://editor.swagger.io')
echo "$unauth" | head -1 | grep -q ' 401' && ok "request without credentials still answers 401" || bad "401 with Origin" "$(echo "$unauth" | head -1)"
echo "$unauth" | grep -qi '^access-control-allow-origin: https://editor.swagger.io' && ok "the 401 carries CORS headers (browser can read it)" || bad "401 carries CORS headers" "$unauth"

# ---------------------------------------------------------------------------------- 10. admin: rotate key

section "10. Admin - rotate a tenant's API key (ADMIN_KEY, default local-admin-key)"
ADMIN_KEY=${ADMIN_KEY:-local-admin-key}
acall() { # METHOD PATH [curl args]  (admin key)
  local m=$1 p=$2
  shift 2
  req "$m" "$p" -H "X-Admin-Key: $ADMIN_KEY" "$@"
}
OLD_KEY=${KEY[7]}
tcall 7 GET /tenants
status_is "tenant 7 works with its current key" 200
tcall 7 GET /webhooks
HOOKS_BEFORE=$(jx "len(d)")
acall POST "/admin/tenants/${CODE[7]}/rotate-key"
status_is "admin rotates tenant 7's key" 200
json_is "response: same tenant, a NEW whk_ key" "d['code']=='${CODE[7]}' and d['id']=='${TID[7]}' and d['apiKey'].startswith('whk_') and d['apiKey']!='$OLD_KEY'"
KEY[7]=$(jx "d['apiKey']")
req GET /tenants -H "X-Tenant-ID: ${CODE[7]}" -H "X-API-Key: $OLD_KEY"
unauthorized "the OLD key stops working immediately"
tcall 7 GET /tenants
status_is "the new key works" 200
tcall 7 GET /webhooks
equals "tenant 7 still owns the same $HOOKS_BEFORE webhooks after rotation" "$HOOKS_BEFORE" "$(jx "len(d)")"
tcall 8 GET /tenants
status_is "ISOLATION: tenant 8 and its key are unaffected" 200
second_key=${KEY[7]}
acall POST "/admin/tenants/${CODE[7]}/rotate-key"
status_is "rotating again" 200
KEY[7]=$(jx "d['apiKey']")
req GET /tenants -H "X-Tenant-ID: ${CODE[7]}" -H "X-API-Key: $second_key"
unauthorized "the previous new key is invalid after the second rotation"
tcall 7 GET /tenants
status_is "only the latest key works" 200

acall POST "/admin/tenants/NOSUCH$RUN/rotate-key"
status_is "unknown tenant code" 404
json_is "404 names the code" "'NOSUCH$RUN' in d['detail']"
req POST "/admin/tenants/${CODE[7]}/rotate-key"
status_is "no admin key" 401
json_is "401 names X-Admin-Key" "'X-Admin-Key' in d['detail']"
req POST "/admin/tenants/${CODE[7]}/rotate-key" -H "X-Admin-Key: wrong-key"
status_is "wrong admin key" 401
req POST "/admin/tenants/${CODE[7]}/rotate-key" -H "X-Admin-Key: ${KEY[7]}"
status_is "a tenant API key is not an admin key" 401
req POST "/admin/tenants/${CODE[7]}/rotate-key" -H "X-Tenant-ID: ${CODE[7]}" -H "X-API-Key: ${KEY[7]}"
status_is "tenant headers do not grant admin access" 401
tcall 7 GET /tenants
status_is "failed admin attempts did not rotate the key" 200
acall GET "/admin/tenants/${CODE[7]}/rotate-key"
status_is "GET on the rotate endpoint is not allowed" 405

# ---------------------------------------------------------------------------------- summary

printf '\n\033[1m== Summary\033[0m\n'
printf '  tenants created this run: 10 (+ extras)   run id: %s\n' "$RUN"
printf '  passed: \033[32m%d\033[0m   failed: \033[31m%d\033[0m\n' "$PASS" "$FAIL"
if [ "$FAIL" -gt 0 ]; then
  printf '\nFailed checks:\n'
  printf '  - %s\n' "${FAILED[@]}"
  exit 1
fi
exit 0
