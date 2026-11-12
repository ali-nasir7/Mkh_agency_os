#!/usr/bin/env bash
# DISASTER RECOVERY ONLY: replaces the production database and files with a backup. Destroys current data.
#   infra/scripts/restore.sh /srv/backups/20261110T020000Z
# Asks for the literal word RESTORE. Takes a safety backup of the current state first.
set -euo pipefail
cd "$(dirname "$0")/../.."
SRC="${1:?Usage: restore.sh <backup folder>}"
ENV_FILE="${ENV_FILE:-.env.prod}"
COMPOSE=(docker compose -f infra/docker-compose.prod.yml --env-file "$ENV_FILE")
DB_NAME="$(grep -E '^DB_NAME=' "$ENV_FILE" | cut -d= -f2- || true)"; DB_NAME="${DB_NAME:-mkh_agency_os}"
DB_USER="$(grep -E '^DB_USERNAME=' "$ENV_FILE" | cut -d= -f2- || true)"; DB_USER="${DB_USER:-mkhs}"

(cd "$SRC" && sha256sum -c SHA256SUMS)
read -r -p "This REPLACES the production database '$DB_NAME' and all files with $SRC. Type RESTORE to continue: " answer
[ "$answer" = "RESTORE" ] || { echo "Cancelled."; exit 1; }

echo "== safety backup of the current state"
bash infra/scripts/backup.sh

echo "== stopping the app (database stays up)"
"${COMPOSE[@]}" stop web backend

echo "== database"
"${COMPOSE[@]}" exec -T postgres psql -U "$DB_USER" -d postgres -v ON_ERROR_STOP=1 \
  -c "DROP DATABASE IF EXISTS $DB_NAME WITH (FORCE)" -c "CREATE DATABASE $DB_NAME OWNER $DB_USER"
"${COMPOSE[@]}" exec -T postgres pg_restore -U "$DB_USER" -d "$DB_NAME" --no-owner --exit-on-error < "$SRC/db.dump"

echo "== files"
# inside the backend image, so the files end up owned by its real non-root 'app' user
"${COMPOSE[@]}" run --rm --no-deps --user root -v "$(cd "$SRC" && pwd)":/b:ro --entrypoint bash backend \
  -c 'find /app/storage -mindepth 1 -delete && tar xzf /b/files.tgz -C /app/storage && chown -R app:app /app/storage'

echo "== starting the app"
"${COMPOSE[@]}" up -d backend web
echo "Restore finished. Check https://<SITE_ADDRESS>/actuator/health and sign in."
