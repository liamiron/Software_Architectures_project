#!/bin/bash
# Database-per-service provisioning (runs once, on first start of an empty data volume).
#
# Each domain service gets:
#   * its own LOGIN role   (<service>_user)
#   * its own database     (<service>_db), OWNED by that role
#   * CONNECT revoked from PUBLIC, so no other service role can even open a session.
# This enforces AGENTS.md guardrail 1 (strict data isolation) at the database level.
set -euo pipefail

create_service_database() {
  local service="$1"
  local password="$2"
  local role="${service}_user"
  local db="${service}_db"

  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-SQL
	CREATE ROLE ${role} LOGIN PASSWORD '${password}';
	CREATE DATABASE ${db} OWNER ${role};
	REVOKE ALL ON DATABASE ${db} FROM PUBLIC;
	GRANT CONNECT, TEMPORARY ON DATABASE ${db} TO ${role};
SQL

  # Only the owner may create objects in the default schema of its own database.
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "${db}" <<-SQL
	REVOKE ALL ON SCHEMA public FROM PUBLIC;
	ALTER SCHEMA public OWNER TO ${role};
SQL
  echo "Provisioned isolated database ${db} for role ${role}"
}

# Service roles must not be able to use the maintenance databases either.
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-SQL
	REVOKE CONNECT ON DATABASE postgres FROM PUBLIC;
	REVOKE CONNECT ON DATABASE template1 FROM PUBLIC;
SQL

create_service_database catalog      "${CATALOG_DB_PASSWORD:-catalog_pw}"
create_service_database bidding      "${BIDDING_DB_PASSWORD:-bidding_pw}"
create_service_database notification "${NOTIFICATION_DB_PASSWORD:-notification_pw}"
create_service_database payment      "${PAYMENT_DB_PASSWORD:-payment_pw}"
