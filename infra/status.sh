#!/usr/bin/env bash
# Health and status of the production stack (read-only):   bash infra/status.sh
set -uo pipefail
cd "$(dirname "$0")/.."
ENV_FILE="${ENV_FILE:-$PWD/.env.prod}"
BACKUP_DIR="${BACKUP_DIR:-/srv/backups}"
C=(docker compose -f infra/docker-compose.prod.yml --env-file "$ENV_FILE")
env_get() { grep -E "^$1=" "$ENV_FILE" | tail -1 | cut -d= -f2-; }
SITE="$(env_get SITE_ADDRESS)"; DBU="$(env_get DB_USERNAME)"; DBN="$(env_get DB_NAME)"

echo "== Containers"
"${C[@]}" ps --format 'table {{.Service}}\t{{.Status}}\t{{.Ports}}'

echo; echo "== Application"
printf '   public health   : %s\n' "$(curl -sS --max-time 10 "https://$SITE/actuator/health" 2>&1 | head -c 120)"
printf '   frontend        : %s\n' "$(curl -sS --max-time 10 -o /dev/null -w 'HTTP %{http_code}' "https://$SITE/" 2>&1)"
printf '   anonymous API   : %s (401 expected)\n' "$(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' "https://$SITE/api/v1/clients" 2>&1)"
EXP="$(echo | openssl s_client -connect "$SITE:443" -servername "$SITE" 2>/dev/null | openssl x509 -noout -enddate 2>/dev/null | cut -d= -f2)"
printf '   TLS certificate : %s\n' "${EXP:-not available}"

echo; echo "== Database"
"${C[@]}" exec -T postgres psql -U "$DBU" -d "$DBN" -Atc "select '   migrations: '||count(*)||' (latest V'||max(version::int)||'), failed: '||count(*) filter (where not success) from flyway_schema_history" 2>/dev/null \
  || echo "   database not reachable"
"${C[@]}" exec -T postgres psql -U "$DBU" -d "$DBN" -Atc "select '   size: '||pg_size_pretty(pg_database_size(current_database()))||', users: '||(select count(*) from app_user)" 2>/dev/null

echo; echo "== Email outbox (last 24 h)"
"${C[@]}" exec -T postgres psql -U "$DBU" -d "$DBN" -Atc "select '   '||status||': '||count(*) from email_delivery where created_at > now() - interval '24 hours' group by status order by 1" 2>/dev/null

echo; echo "== Disk and memory"
df -h / "$BACKUP_DIR" 2>/dev/null | awk 'NR==1 || /\//' | sed 's/^/   /'
docker stats --no-stream --format '   {{.Name}}: mem {{.MemUsage}}, cpu {{.CPUPerc}}' 2>/dev/null | grep mkh-agency-os
docker system df --format '   docker {{.Type}}: {{.Size}} (reclaimable {{.Reclaimable}})' 2>/dev/null

echo; echo "== Backups ($BACKUP_DIR)"
ls -1d "$BACKUP_DIR"/20*Z 2>/dev/null | tail -3 | while read -r d; do echo "   $d ($(du -sh "$d" | cut -f1))"; done
[ -f "$BACKUP_DIR/deployments.log" ] && { echo "   last deployments:"; tail -3 "$BACKUP_DIR/deployments.log" | sed 's/^/     /'; }
