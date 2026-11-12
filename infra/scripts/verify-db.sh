#!/usr/bin/env bash
# Applies every Flyway migration in order to a fresh database and runs the
# database business-rule tests. Needs psql and a PostgreSQL 16 server.
#   DB_ADMIN_URL   superuser connection (default: postgres on localhost via peer/su)
#   DB_TEST_NAME   database to (re)create (default: mkh_migtest)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DB="${DB_TEST_NAME:-mkh_migtest}"
ADMIN="${DB_ADMIN_URL:-postgresql://postgres@localhost/postgres}"
APP_URL="${DB_APP_URL:-postgresql://mkh:mkh_dev_only@localhost/$DB}"
psql "$ADMIN" -qc "DROP DATABASE IF EXISTS $DB" -c "CREATE DATABASE $DB OWNER mkh"
for f in $(ls "$ROOT"/backend/src/main/resources/db/migration/V*.sql | sort -V); do
  psql "$APP_URL" -v ON_ERROR_STOP=1 -q -f "$f" >/dev/null
  echo "applied $(basename "$f")"
done
psql "$APP_URL" -q -f "$ROOT/backend/src/test/resources/db/constraint-tests.sql" 2>&1 | sed 's/psql:[^:]*:[0-9]*: //' | grep -E "PASS|FAIL|ERROR"
psql "$APP_URL" -q -f "$ROOT/backend/src/test/resources/db/constraint-tests.sql" 2>&1 | grep -q "ALL DATABASE CONSTRAINT TESTS PASSED"
