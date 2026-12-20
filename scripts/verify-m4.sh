#!/usr/bin/env bash
# Milestone 4 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait      Requires: curl, jq
set -uo pipefail
GATEWAY=http://localhost:8080
failures=0

check() {
  local name="$1"; shift
  if "$@" >/dev/null 2>&1; then echo "  [PASS] $name"; else echo "  [FAIL] $name"; failures=$((failures+1)); fi
}
not() { ! "$@"; }

echo "1. Redis container health & bidding-service readiness"
check "redis container is healthy" test "$(docker inspect -f '{{.State.Health.Status}}' "$(docker compose ps -q redis)")" = healthy
check "bidding-service reports redis UP" test "$(curl -s "$GATEWAY/health/bidding" | jq -r '.components.redis.status')" = UP

echo "2. Network isolation"
check "api-gateway cannot resolve redis" not docker compose exec -T api-gateway getent hosts redis

echo "3. WebSocket upgrade through api-gateway"
AUCTION_ID="$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen | tr '[:upper:]' '[:lower:]')"
ws_code="$(curl -s -o /dev/null -w '%{http_code}' -i -N \
  -H 'Connection: Upgrade' -H 'Upgrade: websocket' \
  -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' \
  --max-time 2 "http://localhost:8080/ws/auctions/$AUCTION_ID" || true)"
check "WebSocket handshake returns 101 Switching Protocols" test "$ws_code" -eq 101

echo
if [ "$failures" -eq 0 ]; then echo "Milestone 4 verification PASSED"; exit 0; fi
echo "Milestone 4 verification FAILED ($failures check(s))"; exit 1
