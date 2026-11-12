#!/usr/bin/env bash
# Full live verification: fresh DB + rebuilt backend, live API suite, production frontend build, browser E2E.
# Needs: PostgreSQL 16 running locally, Chrome, the SMTP sink (tools/live/smtp_sink.py) on 127.0.0.1:1025.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
"$ROOT/tools/live/fresh.sh" || exit 1
python3 "$ROOT/tools/live/live_api_test.py" http://localhost:8080 /tmp/live/mail > /tmp/live/api-run.txt 2>&1; API=$?
tail -1 /tmp/live/api-run.txt
(cd "$ROOT/frontend" && npm run build > /tmp/live/fe-build.log 2>&1) || { tail -20 /tmp/live/fe-build.log; exit 1; }
pkill -f "vite preview" || true; sleep 1
(cd "$ROOT/frontend" && npx vite preview --port 5173 --strictPort > /tmp/live/preview.log 2>&1 &)
sleep 3
python3 "$ROOT/tools/live/e2e_live.py" http://localhost:5173 /tmp/live/mail > /tmp/live/e2e-run.txt 2>&1; E2E=$?
tail -1 /tmp/live/e2e-run.txt
echo "server errors logged: $(grep -c ' ERROR ' /tmp/live/backend.log)"
exit $(( API || E2E ))
