#!/usr/bin/env bash
# Milestone 1 end-to-end verification against the running Docker Compose stack.
# Prerequisite: docker compose up --build -d --wait      Requires: curl, jq
set -uo pipefail
GATEWAY=http://localhost:8080
SERVICES=(catalog bidding notification payment)
failures=0

check() { # name, command...
  local name="$1"; shift
  if "$@" >/dev/null 2>&1; then echo "  [PASS] $name"; else echo "  [FAIL] $name"; failures=$((failures+1)); fi
}
not() { ! "$@"; }
healthy() { [ "$(docker inspect -f '{{.State.Health.Status}}' "$(docker compose ps -q "$1")")" = healthy ]; }
json_eq() { [ "$(curl -s "$1" | jq -r "$2")" = "$3" ]; }

echo "1. Container health"
for c in postgres rabbitmq api-gateway catalog-service bidding-service notification-service payment-service; do
  check "$c is healthy" healthy "$c"
done

echo "2. Gateway health"
check "api-gateway /actuator/health is UP" json_eq "$GATEWAY/actuator/health" .status UP

echo "3. Service health through the gateway (own DB + broker)"
for s in "${SERVICES[@]}"; do
  check "$s overall UP" json_eq "$GATEWAY/health/$s" .status UP
  check "$s db UP"      json_eq "$GATEWAY/health/$s" .components.db.status UP
  check "$s rabbit UP"  json_eq "$GATEWAY/health/$s" .components.rabbit.status UP
done

echo "4. Database isolation"
psql_as() { docker compose exec -T -e "PGPASSWORD=$1_pw" postgres psql -h 127.0.0.1 -U "$1_user" -d "$2_db" -tAc 'SELECT 1'; }
for role in "${SERVICES[@]}"; do
  for db in "${SERVICES[@]}"; do
    if [ "$role" = "$db" ]; then check "${role}_user -> ${db}_db allowed" psql_as "$role" "$db"
    else check "${role}_user -> ${db}_db denied" not psql_as "$role" "$db"; fi
  done
done

echo "5. Broker topology"
ex="$(docker compose exec -T rabbitmq rabbitmqctl -q list_exchanges -p auction name type)"
qs="$(docker compose exec -T rabbitmq rabbitmqctl -q list_queues -p auction name)"
check "exchange auction.events (topic)"     grep -Eq '^auction\.events[[:space:]]+topic' <<<"$ex"
check "exchange auction.events.dlx (topic)" grep -Eq '^auction\.events\.dlx[[:space:]]+topic' <<<"$ex"
check "queue auction.events.dlq"            grep -Eq '^auction\.events\.dlq' <<<"$qs"

echo "6. Network isolation"
check "api-gateway cannot resolve postgres" not docker compose exec -T api-gateway getent hosts postgres
check "api-gateway cannot resolve rabbitmq" not docker compose exec -T api-gateway getent hosts rabbitmq

echo
if [ "$failures" -eq 0 ]; then echo "Milestone 1 verification PASSED"; exit 0; fi
echo "Milestone 1 verification FAILED ($failures check(s))"; exit 1
