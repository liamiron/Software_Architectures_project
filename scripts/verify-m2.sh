#!/usr/bin/env bash
# Milestone 2 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait      Requires: curl, jq
set -uo pipefail
GATEWAY=http://localhost:8080
failures=0

check() {
  local name="$1"; shift
  if "$@" >/dev/null 2>&1; then echo "  [PASS] $name"; else echo "  [FAIL] $name"; failures=$((failures+1)); fi
}

echo "1. Internal seeding endpoint is NOT exposed via api-gateway"
code="$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' "$GATEWAY/api/internal/auctions")"
check "POST /api/internal/auctions via gateway returns 404" test "$code" -eq 404

echo "2. Seed a live auction inside bidding-service"
AUCTION_ID="$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen | tr '[:upper:]' '[:lower:]')"
START="$(date -u -d '1 minute ago' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v-1M +%Y-%m-%dT%H:%M:%SZ)"
END="$(date -u -d '10 minutes' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v+10M +%Y-%m-%dT%H:%M:%SZ)"
SEED="{\"auctionId\":\"$AUCTION_ID\",\"artistId\":\"artist-m2\",\"startingPrice\":100.00,\"reservePrice\":150.00,\"startTimeUtc\":\"$START\",\"endTimeUtc\":\"$END\"}"
seed_code="$(docker compose exec -T bidding-service curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d "$SEED" http://localhost:8080/api/internal/auctions)"
check "Seed auction inside bidding-service returns 201" test "$seed_code" -eq 201

echo "3. Place bids through api-gateway (:8080)"
b1="$(curl -s -w '\n%{http_code}' -X POST -H 'Content-Type: application/json' -d '{"bidderId":"collector-a","amount":125.00}' "$GATEWAY/api/auctions/$AUCTION_ID/bids")"
check "First bid returns 201" test "$(tail -n1 <<<"$b1")" -eq 201
check "First bid sequenceNumber == 1" test "$(head -n1 <<<"$b1" | jq -r '.sequenceNumber')" -eq 1

b2="$(curl -s -w '\n%{http_code}' -X POST -H 'Content-Type: application/json' -d '{"bidderId":"collector-b","amount":175.50}' "$GATEWAY/api/auctions/$AUCTION_ID/bids")"
check "Second bid returns 201" test "$(tail -n1 <<<"$b2")" -eq 201
check "Second bid sequenceNumber == 2 & outbids collector-a" bash -c "test \"$(head -n1 <<<"$b2" | jq -r '.sequenceNumber')\" -eq 2 && test \"$(head -n1 <<<"$b2" | jq -r '.previousBidderId')\" = collector-a"

blow="$(curl -s -w '\n%{http_code}' -X POST -H 'Content-Type: application/json' -d '{"bidderId":"collector-c","amount":150.00}' "$GATEWAY/api/auctions/$AUCTION_ID/bids")"
check "Too-low bid returns 409 BID_TOO_LOW" bash -c "test \"$(tail -n1 <<<"$blow")\" -eq 409 && test \"$(head -n1 <<<"$blow" | jq -r '.code')\" = BID_TOO_LOW"

echo "4. Chronological bid history through api-gateway"
hist="$(curl -s "$GATEWAY/api/auctions/$AUCTION_ID/bids")"
check "GET bid history returns 2 ordered bids" bash -c "test \"$(jq 'length' <<<"$hist")\" -eq 2 && test \"$(jq '.[0].sequenceNumber' <<<"$hist")\" -eq 1 && test \"$(jq '.[1].sequenceNumber' <<<"$hist")\" -eq 2"

echo
if [ "$failures" -eq 0 ]; then echo "Milestone 2 verification PASSED"; exit 0; fi
echo "Milestone 2 verification FAILED ($failures check(s))"; exit 1
