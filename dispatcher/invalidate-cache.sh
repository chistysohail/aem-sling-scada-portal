#!/bin/sh
set -eu

# Drain POST request body so Apache mod_cgid does not reset the connection
if [ "${CONTENT_LENGTH:-0}" -gt 0 ] 2>/dev/null; then
  dd bs=1 count="${CONTENT_LENGTH}" of=/dev/null 2>/dev/null || true
fi

CACHE_DIR="/var/cache/apache2/mod_cache_disk"
ACTION=$(printf '%s' "${HTTP_CQ_ACTION:-Activate}" | tr -cd 'A-Za-z0-9_-')
HANDLE=$(printf '%s' "${HTTP_CQ_HANDLE:-/content/scada/incidents}" | tr -cd 'A-Za-z0-9/_-')

[ -n "$ACTION" ] || ACTION="Activate"
[ -n "$HANDLE" ] || HANDLE="/content/scada/incidents"

REMOVED=0
if [ -d "$CACHE_DIR" ]; then
  REMOVED=$(find "$CACHE_DIR" -type f 2>/dev/null | wc -l | tr -d ' ')
  find "$CACHE_DIR" -mindepth 1 -delete 2>/dev/null || true
fi

TIMESTAMP=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
echo "[dispatcher-flush] ${TIMESTAMP} action=${ACTION} handle=${HANDLE} removed_files=${REMOVED}" >&2

BODY=$(printf '{"invalidated":true,"action":"%s","handle":"%s","removedFiles":%s,"timestamp":"%s"}\n' \
  "$ACTION" "$HANDLE" "$REMOVED" "$TIMESTAMP")
BODY_LEN=$(printf '%s' "$BODY" | wc -c | tr -d ' ')

printf "Status: 200 OK\r\n"
printf "Content-Type: application/json; charset=UTF-8\r\n"
printf "Content-Length: %s\r\n" "$BODY_LEN"
printf "Cache-Control: no-store\r\n"
printf "X-Dispatcher-Flush: %s\r\n" "$ACTION"
printf "\r\n"
printf '%s' "$BODY"
