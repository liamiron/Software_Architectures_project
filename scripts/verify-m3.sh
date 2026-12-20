#!/usr/bin/env bash
# Milestone 3 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait      Requires: curl, jq
set -uo pipefail
GATEWAY=http://localhost:8080
failures=0

check() {
  local name="$1"; shift
  if "$@" >/dev/null 2>&1; then echo "  [PASS] $name"; else echo "  [FAIL] $name"; failures=$((failures+1)); fi
}

echo "1. Seed a short-lived auction (closes in 4 seconds) and place 2 bids via api-gateway"
AUCTION_ID="$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen | tr '[:upper:]' '[:lower:]')"
START="$(date -u -d '10 seconds ago' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v-10S +%Y-%m-%dT%H:%M:%SZ)"
END="$(date -u -d '4 seconds' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v+4S +%Y-%m-%dT%H:%M:%SZ)"
SEED="{\"auctionId\":\"$AUCTION_ID\",\"artistId\":\"artist-m3\",\"startingPrice\":100.00,\"reservePrice\":150.00,\"startTimeUtc\":\"$START\",\"endTimeUtc\":\"$END\"}"
seed_code="$(docker compose exec -T bidding-service curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d "$SEED" http://localhost:8080/api/internal/auctions)"
check "Seed auction returns 201" test "$seed_code" -eq 201

c1="$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{"bidderId":"m3-buyer-1","amount":120.00}' "$GATEWAY/api/auctions/$AUCTION_ID/bids")"
c2="$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{"bidderId":"m3-buyer-2","amount":175.00}' "$GATEWAY/api/auctions/$AUCTION_ID/bids")"
check "Both bids accepted (201)" test "$c1" -eq 201 -a "$c2" -eq 201

echo "2. Wait for ShedLock closing scheduler and outbox relay (6 seconds)..."
sleep 6

status="$(curl -s "$GATEWAY/api/auctions/$AUCTION_ID" | jq -r '.status')"
check "Auction automatically transitioned to CLOSED" test "$status" = "CLOSED"

echo "3. Verify transactional outbox rows in bidding_db are all published"
keys="$(docker compose exec -T -e PGPASSWORD=bidding_pw postgres psql -h 127.0.0.1 -U bidding_user -d bidding_db -tAc "SELECT routing_key FROM outbox_events WHERE aggregate_id = '$AUCTION_ID' AND published_at_utc IS NOT NULL;")"
check "bid.placed published"          grep -q 'bid\.placed' <<<"$keys"
check "bid.outbid published"          grep -q 'bid\.outbid' <<<"$keys"
check "auction.ending_soon published" grep -q 'auction\.ending_soon' <<<"$keys"
check "auction.closed published"      grep -q 'auction\.closed' <<<"$keys"

unpub="$(docker compose exec -T -e PGPASSWORD=bidding_pw postgres psql -h 127.0.0.1 -U bidding_user -d bidding_db -tAc "SELECT count(*) FROM outbox_events WHERE aggregate_id = '$AUCTION_ID' AND published_at_utc IS NULL;" | tr -d '[:space:]')"
check "Zero unpublished outbox events remaining" test "$unpub" -eq 0

echo "4. Verify ShedLock table recorded distributed closing locks"
locks="$(docker compose exec -T -e PGPASSWORD=bidding_pw postgres psql -h 127.0.0.1 -U bidding_user -d bidding_db -tAc "SELECT count(*) FROM shedlock WHERE name IN ('bidding_ending_soon','bidding_close_expired');" | tr -d '[:space:]')"
check "ShedLock rows present for closing schedulers" test "$locks" -eq 2

echo
if [ "$failures" -eq 0 ]; then echo "Milestone 3 verification PASSED"; exit 0; fi
echo "Milestone 3 verification FAILED ($failures check(s))"; exit 1
