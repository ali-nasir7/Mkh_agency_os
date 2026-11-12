#!/usr/bin/env bash
# Proves a backup can be restored WITHOUT touching production data: restores db.dump into a throwaway database
# (mkh_restore_check) inside the running postgres container, counts key tables, compares them with production,
# checks the files archive, then drops the throwaway database.
#   infra/scripts/verify-backup.sh /srv/backups/20261110T020000Z
set -euo pipefail
cd "$(dirname "$0")/../.."
SRC="${1:?Usage: verify-backup.sh <backup folder>}"
ENV_FILE="${ENV_FILE:-.env.prod}"
COMPOSE=(docker compose -f infra/docker-compose.prod.yml --env-file "$ENV_FILE")
DB_NAME="$(grep -E '^DB_NAME=' "$ENV_FILE" | cut -d= -f2- || true)"; DB_NAME="${DB_NAME:-mkh_agency_os}"
DB_USER="$(grep -E '^DB_USERNAME=' "$ENV_FILE" | cut -d= -f2- || true)"; DB_USER="${DB_USER:-mkhs}"
CHECK=mkh_restore_check

(cd "$SRC" && sha256sum -c SHA256SUMS)
tar tzf "$SRC/files.tgz" > /dev/null && echo "files.tgz: readable ($(tar tzf "$SRC/files.tgz" | grep -vc '/$') files)"

psql() { "${COMPOSE[@]}" exec -T postgres psql -U "$DB_USER" -v ON_ERROR_STOP=1 -At "$@"; }
psql -d postgres -c "DROP DATABASE IF EXISTS $CHECK" -c "CREATE DATABASE $CHECK"
trap 'psql -d postgres -c "DROP DATABASE IF EXISTS '"$CHECK"'" >/dev/null' EXIT
"${COMPOSE[@]}" exec -T postgres pg_restore -U "$DB_USER" -d "$CHECK" --no-owner --exit-on-error < "$SRC/db.dump"

Q="SELECT (SELECT count(*) FROM flyway_schema_history WHERE success)||' migrations, '||(SELECT count(*) FROM app_user)||' users, '||
   (SELECT count(*) FROM client)||' clients, '||(SELECT count(*) FROM invoice)||' invoices, '||(SELECT count(*) FROM quotation)||' quotations, '||
   (SELECT count(*) FROM audit_log)||' audit rows'"
echo "restored  : $(psql -d "$CHECK" -c "$Q")"
echo "production: $(psql -d "$DB_NAME" -c "$Q")   (production may be ahead if it changed since the backup)"
echo "RESTORE CHECK PASSED"
