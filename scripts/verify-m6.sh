#!/usr/bin/env bash
# Milestone 6 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait      Requires: curl, jq
set -uo pipefail
GATEWAY=http://localhost:8080
failures=0

check() {
  local name="$1"; shift
  if "$@" >/dev/null 2>&1; then echo "  [PASS] $name"; else echo "  [FAIL] $name"; failures=$((failures+1)); fi
}
not() { ! "$@"; }

echo "1. Seed a 3-second auction and place a winning bid"
AID="$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen | tr '[:upper:]' '[:lower:]')"
START="$(date -u -d '10 seconds ago' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v-10S +%Y-%m-%dT%H:%M:%SZ)"
END="$(date -u -d '3 seconds' +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || date -u -v+3S +%Y-%m-%dT%H:%M:%SZ)"
SEED="{\"auctionId\":\"$AID\",\"artistId\":\"artist-m6\",\"startingPrice\":100.00,\"reservePrice\":150.00,\"startTimeUtc\":\"$START\",\"endTimeUtc\":\"$END\"}"
sc="$(docker compose exec -T bidding-service curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d "$SEED" http://localhost:8080/api/internal/auctions)"
check "Seed auction returns 201" test "$sc" -eq 201

bc="$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{"bidderId":"Maya Rivera","amount":200.00}' "$GATEWAY/api/auctions/$AID/bids")"
check "Winning bid placed (201)" test "$bc" -eq 201

echo "2. Wait for automatic closing + RabbitMQ auction.closed -> payment-service (6 seconds)..."
sleep 6

pstatus="$(curl -s "$GATEWAY/api/payments/auction/$AID" | jq -r '.status')"
check "payment-service created PENDING_CHECKOUT via RabbitMQ" test "$pstatus" = "PENDING_CHECKOUT"

echo "3. Decline -> retry -> idempotent confirm"
dstatus="$(curl -s -X POST -H 'Content-Type: application/json' -d '{"buyerId":"Maya Rivera","paymentMethod":"Test Card 0002 (Decline)"}' "$GATEWAY/api/payments/$AID/confirm" | jq -r '.status')"
check "Decline test card sets status FAILED" test "$dstatus" = "FAILED"

ref1="$(curl -s -X POST -H 'Content-Type: application/json' -d '{"buyerId":"Maya Rivera","paymentMethod":"Visa 4242"}' "$GATEWAY/api/payments/$AID/confirm" | jq -r '.providerReference')"
check "Valid card sets status COMPLETED with MUNA-TX ref" grep -q '^MUNA-TX-' <<<"$ref1"

ref2="$(curl -s -X POST -H 'Content-Type: application/json' -d '{"buyerId":"Maya Rivera","paymentMethod":"Mastercard 8819"}' "$GATEWAY/api/payments/$AID/confirm" | jq -r '.providerReference')"
check "Repeat confirm is idempotent (same providerReference)" test "$ref1" = "$ref2"

echo "4. Append-only audit log"
tr="$(curl -s "$GATEWAY/api/payments/auction/$AID/audit" | jq -r '[.[].toStatus] | join(",")')"
check "Audit trail recorded PENDING_CHECKOUT,FAILED,COMPLETED" test "$tr" = "PENDING_CHECKOUT,FAILED,COMPLETED"
check "DELETE on payment_audit_log blocked by PostgreSQL trigger" not docker compose exec -T -e PGPASSWORD=payment_pw postgres psql -h 127.0.0.1 -U payment_user -d payment_db -c "DELETE FROM payment_audit_log WHERE auction_id = '$AID';"

echo
if [ "$failures" -eq 0 ]; then echo "Milestone 6 verification PASSED"; exit 0; fi
echo "Milestone 6 verification FAILED ($failures check(s))"; exit 1
