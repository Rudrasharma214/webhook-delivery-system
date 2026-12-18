#!/usr/bin/env bash
#
# Shared by the test scripts: collects results while a script runs and writes an HTML report when it ends.
#
#   source "$(dirname "${BASH_SOURCE[0]}")/lib/report.sh"
#   report_start <slug> "<title>"          once, near the top
#   trap 'report_finish $?' EXIT           so the report is written however the script ends
#   report_event section "<name>"          starts a section
#   report_request METHOD PATH [curl args] before each curl call: remembers the tenant, body and headers sent
#   report_check pass|fail "<check>" "<detail>"   a result, with the last request, STATUS and BODY attached
#   report_no_request                      the next checks are not about an HTTP call
#   report_context METHOD PATH TENANT BODY STATUS RESPONSE   describes a call made some other way
#   report_event note "<text>"             an information line
#   report_event meta "<label>" "<value>"  a line in the report header
#   report_event thead "<col>" ...         a table header, then report_event trow "<cell>" ... for each row
#
# Env: REPORT_DIR (default test-scripts/reports/<today, YYYY-MM-DD>). The report is <REPORT_DIR>/<slug>.html
#      and is overwritten by the next run of the same script on the same day.

REPORT_LIB_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPORT_DIR=${REPORT_DIR:-$REPORT_LIB_DIR/../reports/$(date +%Y-%m-%d)}

report_start() { # SLUG TITLE
  REPORT_SLUG=$1
  REPORT_TITLE=$2
  REPORT_STARTED=$(date +%s)
  REPORT_LOG=$(mktemp)
}

report_event() { # KIND FIELD...   (fields are joined with tabs; tabs and newlines inside a field become spaces)
  [ -n "${REPORT_LOG:-}" ] || return 0
  local line="" field
  for field in "$@"; do
    line+="$(printf '%s' "$field" | tr '\t\r\n' '   ')"$'\t'
  done
  printf '%s\n' "${line%$'\t'}" >> "$REPORT_LOG"
}

report_request() { # METHOD PATH [curl args]: picks the tenant, request body and notable headers out of the curl arguments
  REPORT_REQ_METHOD=$1
  REPORT_REQ_PATH=$2
  REPORT_REQ_TENANT=""
  REPORT_REQ_BODY=""
  REPORT_REQ_HEADERS=""
  REPORT_OVERRIDE=""
  shift 2
  while [ $# -gt 0 ]; do
    case $1 in
      -H)
        case ${2:-} in
          X-Tenant-ID:*) REPORT_REQ_TENANT=${2#X-Tenant-ID: } ;;
          X-Admin-Key:*) REPORT_REQ_TENANT="admin" ;;
          Idempotency-Key:*|Origin:*) REPORT_REQ_HEADERS+="${2}; " ;;
        esac
        shift $(($# > 1 ? 2 : 1)) ;;
      -d) REPORT_REQ_BODY=${2:-}; shift $(($# > 1 ? 2 : 1)) ;;
      *) shift ;;
    esac
  done
}

report_no_request() {
  REPORT_REQ_METHOD=""
  REPORT_OVERRIDE=""
}

report_context() { # METHOD PATH TENANT BODY STATUS RESPONSE
  REPORT_REQ_METHOD=$1
  REPORT_REQ_PATH=$2
  REPORT_REQ_TENANT=$3
  REPORT_REQ_BODY=$4
  REPORT_REQ_HEADERS=""
  REPORT_OVERRIDE=1
  REPORT_STATUS=$5
  REPORT_RESPONSE=$6
}

report_check() { # KIND CHECK DETAIL: uses STATUS and BODY of the script unless report_context set its own
  if [ -z "${REPORT_REQ_METHOD:-}" ]; then
    report_event "$1" "$2" "$3"
  elif [ -n "${REPORT_OVERRIDE:-}" ]; then
    report_event "$1" "$2" "$3" "$REPORT_REQ_METHOD" "$REPORT_REQ_PATH" "$REPORT_REQ_TENANT" "$REPORT_REQ_BODY" "$REPORT_STATUS" "$REPORT_RESPONSE" "${REPORT_REQ_HEADERS:-}"
  else
    report_event "$1" "$2" "$3" "$REPORT_REQ_METHOD" "$REPORT_REQ_PATH" "$REPORT_REQ_TENANT" "$REPORT_REQ_BODY" "${STATUS:-}" "${BODY:-}" "${REPORT_REQ_HEADERS:-}"
  fi
}

report_finish() { # EXIT_CODE
  [ -n "${REPORT_LOG:-}" ] && [ -f "$REPORT_LOG" ] || return 0
  mkdir -p "$REPORT_DIR"
  if python3 "$REPORT_LIB_DIR/report.py" "$REPORT_LOG" "$REPORT_TITLE" "$REPORT_STARTED" "${1:-0}" "$REPORT_DIR/$REPORT_SLUG.html"; then
    printf '\nHTML report: %s/%s.html\n' "$(cd "$REPORT_DIR" && pwd)" "$REPORT_SLUG"
  fi
  rm -f "$REPORT_LOG"
}
