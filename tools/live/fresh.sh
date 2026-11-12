#!/usr/bin/env bash
# Fresh live environment: empty database, empty mailbox, rebuilt jar, backend restarted. Test helper.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
pkill -f agency-os-1.0.0.jar || true; sleep 1
PGPASSWORD="${PG_ADMIN_PASSWORD:-pg_local_only}" psql -h localhost -U postgres -qc "DROP DATABASE IF EXISTS mkh_live WITH (FORCE)" -qc "CREATE DATABASE mkh_live OWNER mkh"
rm -rf /tmp/live/mail/* /tmp/live/storage/*
"$ROOT/tools/live/rebuild-restart.sh"
sleep 3
