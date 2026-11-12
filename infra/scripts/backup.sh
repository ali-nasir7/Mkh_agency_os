#!/usr/bin/env bash
# Backs up the production database and uploaded/generated files (docs/08 §6). Run on the VPS from the repo root:
#   infra/scripts/backup.sh                 -> /srv/backups/<UTC timestamp>/{db.dump,files.tgz,SHA256SUMS}
#   BACKUP_DIR=/mnt/x KEEP_DAYS=30 infra/scripts/backup.sh
# Read-only for the app: pg_dump takes a consistent snapshot while the app keeps running. Nothing is deleted
# except backup folders older than KEEP_DAYS inside BACKUP_DIR.
set -euo pipefail
cd "$(dirname "$0")/../.."
ENV_FILE="${ENV_FILE:-.env.prod}"
BACKUP_DIR="${BACKUP_DIR:-/srv/backups}"
KEEP_DAYS="${KEEP_DAYS:-30}"
COMPOSE=(docker compose -f infra/docker-compose.prod.yml --env-file "$ENV_FILE")

DB_NAME="$(grep -E '^DB_NAME=' "$ENV_FILE" | cut -d= -f2- || true)"; DB_NAME="${DB_NAME:-mkh_agency_os}"
DB_USER="$(grep -E '^DB_USERNAME=' "$ENV_FILE" | cut -d= -f2- || true)"; DB_USER="${DB_USER:-mkhs}"

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT="$BACKUP_DIR/$STAMP"
mkdir -p "$OUT"
chmod 700 "$BACKUP_DIR" "$OUT"

echo "== database -> $OUT/db.dump"
"${COMPOSE[@]}" exec -T postgres pg_dump -U "$DB_USER" -d "$DB_NAME" -Fc --no-owner > "$OUT/db.dump"
# a dump that pg_restore cannot list is not a backup
"${COMPOSE[@]}" exec -T postgres pg_restore -l < "$OUT/db.dump" > /dev/null

echo "== files -> $OUT/files.tgz"
docker run --rm -v mkh-agency-os_files:/data:ro -v "$OUT":/b alpine tar czf /b/files.tgz -C /data .

(cd "$OUT" && sha256sum db.dump files.tgz > SHA256SUMS)
chmod 600 "$OUT"/*
echo "== done: $(du -sh "$OUT" | cut -f1) in $OUT"

find "$BACKUP_DIR" -mindepth 1 -maxdepth 1 -type d -name '20*Z' -mtime +"$KEEP_DAYS" -print -exec rm -rf {} + || true
echo "Copy $BACKUP_DIR off the server (it is the only protection against losing the VPS)."
