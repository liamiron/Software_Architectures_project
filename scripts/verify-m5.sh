#!/usr/bin/env bash
# Milestone 5 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait      Requires: curl, jq
set -uo pipefail
FRONTEND=http://localhost:3000
failures=0

check() {
  local name="$1"; shift
  if "$@" >/dev/null 2>&1; then echo "  [PASS] $name"; else echo "  [FAIL] $name"; failures=$((failures+1)); fi
}
not() { ! "$@"; }

echo "1. Frontend container health & MUNA assets"
check "frontend container is healthy" test "$(docker inspect -f '{{.State.Health.Status}}' "$(docker compose ps -q frontend)")" = healthy
check "GET / serves MUNA HTML" bash -c "curl -fsS $FRONTEND/ | grep -q 'MUNA'"
check "GET /muna-logo.jpg returns 200" test "$(curl -s -o /dev/null -w '%{http_code}' "$FRONTEND/muna-logo.jpg")" -eq 200

echo "2. Nginx proxy routes to backend"
START="$(date -u -d '10 seconds ago' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v-10S +%Y-%m-%dT%H:%M:%SZ)"
END="$(date -u -d '5 minutes' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v+5M +%Y-%m-%dT%H:%M:%SZ)"
AID="$(curl -fsS -X POST -H 'Content-Type: application/json' \
  -d "{\"artistId\":\"studio-muna\",\"startingPrice\":100.00,\"reservePrice\":150.00,\"startTimeUtc\":\"$START\",\"endTimeUtc\":\"$END\"}" \
  "$FRONTEND/dev-seed/auctions" | jq -r '.auctionId')"
check "Seed auction via frontend proxy succeeded" test -n "$AID" -a "$AID" != "null"

SEQ="$(curl -fsS -X POST -H 'Content-Type: application/json' \
  -d '{"bidderId":"muna-verify","amount":140.00}' \
  "$FRONTEND/api/auctions/$AID/bids" | jq -r '.sequenceNumber')"
check "Bid via frontend -> api-gateway succeeded (seq 1)" test "$SEQ" -eq 1

echo "3. Network isolation"
check "frontend cannot resolve postgres" not docker compose exec -T frontend getent hosts postgres

echo
if [ "$failures" -eq 0 ]; then echo "Milestone 5 verification PASSED"; exit 0; fi
echo "Milestone 5 verification FAILED ($failures check(s))"; exit 1
