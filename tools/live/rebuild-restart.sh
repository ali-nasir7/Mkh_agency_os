#!/usr/bin/env bash
# Rebuilds the jar and restarts the live backend; prints startup result. Test helper.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
pkill -f agency-os-1.0.0.jar; sleep 1
JH=/usr/lib/jvm/java-25-openjdk-amd64; [ -d "$JH" ] || JH="$JAVA_HOME"   # Java 25 (the build targets release 23)
(cd "$ROOT/backend" && JAVA_HOME="$JH" mvn -B -q -o -DskipTests package > /tmp/live/pkg.log 2>&1) || { tail -30 /tmp/live/pkg.log; exit 1; }
("$ROOT/tools/live/start-backend.sh" > /tmp/live/backend.log 2>&1 &)
for i in $(seq 1 90); do
  sleep 1
  if grep -q "Started AgencyOsApplication\|Started .* in" /tmp/live/backend.log; then grep "Started" /tmp/live/backend.log; exit 0; fi
  if grep -q "APPLICATION FAILED TO START\|Application run failed" /tmp/live/backend.log; then grep -A25 "APPLICATION FAILED\|Description:" /tmp/live/backend.log | head -40; grep -m3 "Caused by" /tmp/live/backend.log; exit 1; fi
done
echo "timeout"; tail -20 /tmp/live/backend.log; exit 1
