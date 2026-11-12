#!/usr/bin/env bash
# MKH Agency OS - the ONE deployment command (first deployment and every update):
#
#   bash infra/deploy.sh                 # from the project folder on the VPS, with .env.prod next to this folder
#   bash infra/deploy.sh --check         # validate .env.prod, DNS and compose config only; changes nothing
#   bash infra/deploy.sh --skip-dns-check  (only if DNS deliberately points elsewhere, e.g. behind a proxy)
#
# What it does, stopping at the first problem with a clear message:
#   1 prerequisites  2 .env.prod  3 compose config  4 existing data (backup before an update)  5 build images
#   6 Caddyfile  7 database + credentials  8 start app, wait for health  9 verify DB / API / HTTPS / frontend / ports
#   10 backup + isolated restore check, deployment record.
# It NEVER removes volumes, never runs "down -v", never drops or recreates the database.
set -Eeuo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
ENV_FILE="${ENV_FILE:-$ROOT/.env.prod}"
BACKUP_DIR="${BACKUP_DIR:-/srv/backups}"
C=(docker compose -f "$ROOT/infra/docker-compose.prod.yml" --env-file "$ENV_FILE")
SKIP_DNS=0
CHECK_ONLY=0

for a in "$@"; do
  case "$a" in
    --skip-dns-check) SKIP_DNS=1 ;;
    --check) CHECK_ONLY=1 ;;
    -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
    *) echo "Unknown option: $a (see --help)"; exit 2 ;;
  esac
done

B=$'\033[1m'; G=$'\033[32m'; R=$'\033[31m'; Y=$'\033[33m'; N=$'\033[0m'
step() { printf '\n%s== %s%s\n' "$B" "$*" "$N"; }
ok()   { printf '   %sOK%s    %s\n' "$G" "$N" "$*"; }
warn() { printf '   %sWARN%s  %s\n' "$Y" "$N" "$*"; }
die()  { printf '\n   %sFAILED%s %s\n\n' "$R" "$N" "$*" >&2; exit 1; }
trap 'die "unexpected error on line $LINENO (command: $BASH_COMMAND)"' ERR

# value of KEY in .env.prod, never sourced (values may contain characters bash would interpret)
env_get() { grep -E "^$1=" "$ENV_FILE" | tail -1 | cut -d= -f2- || true; }
# byte-level carriage-return test (grep on Windows hides a CR before LF, so grep is not used for this)
has_cr() { [ -n "$(tr -cd '\r' < "$1" | head -c 1)" ]; }

# ---------------------------------------------------------------------------------------------------------------
step "1/10 Prerequisites"
command -v docker >/dev/null || die "Docker is not installed. Run: sudo bash infra/server-setup.sh"
docker compose version >/dev/null 2>&1 || die "Docker Compose v2 is missing (package docker-compose-v2). Run: sudo bash infra/server-setup.sh"
if [ "$CHECK_ONLY" = 0 ]; then
  docker info >/dev/null 2>&1 || die "Cannot talk to Docker. Is the daemon running, and is this user root or in the 'docker' group?"
  ok "docker $(docker version --format '{{.Server.Version}}'), compose $(docker compose version --short)"
else
  ok "docker CLI and compose $(docker compose version --short) present (--check: daemon not required)"
fi
for f in infra/docker-compose.prod.yml backend/Dockerfile frontend/Dockerfile frontend/Caddyfile infra/scripts/backup.sh; do
  [ -f "$f" ] || die "Missing $f - run this from a complete copy of the project."
  if has_cr "$f"; then die "$f has Windows line endings. Deploy from git (git clone) or the infra/package.py release archive, not a copied folder."; fi
done
ok "project files present, Linux line endings"
if [ "$CHECK_ONLY" = 0 ]; then
  FREE_GB=$(df -Pk "$(docker info --format '{{.DockerRootDir}}')" | awk 'NR==2{print int($4/1048576)}')
  [ "$FREE_GB" -ge 5 ] || die "Only ${FREE_GB} GB free for Docker; at least 5 GB is needed to build the images."
  ok "${FREE_GB} GB free for Docker"
  MEM_MB=$(awk '/MemTotal/{print int($2/1024)}' /proc/meminfo)
  [ "$MEM_MB" -ge 3500 ] || warn "only ${MEM_MB} MB RAM; the stack is sized for 8 GB (KVM 2)"
fi

# ---------------------------------------------------------------------------------------------------------------
step "2/10 Production configuration ($ENV_FILE)"
[ -f "$ENV_FILE" ] || die ".env.prod not found. Upload it from your PC:  scp .env.prod root@<VPS_IP>:$ROOT/.env.prod"
has_cr "$ENV_FILE" && die ".env.prod has Windows line endings. Fix with:  sed -i 's/\r\$//' $ENV_FILE"
chmod 600 "$ENV_FILE" 2>/dev/null || true
REQUIRED=(SITE_ADDRESS APP_BASE_URL ACME_EMAIL DB_NAME DB_USERNAME DB_PASSWORD JWT_SIGNING_KEY FOUNDER_EMAIL FOUNDER_NAME
          MAIL_HOST MAIL_PORT MAIL_USERNAME MAIL_PASSWORD APP_MAIL_FROM)
for k in "${REQUIRED[@]}"; do
  v="$(env_get "$k")"
  [ -n "$v" ] || die "$k is empty or missing in .env.prod"
  case "$v" in *'<'*|*'>'*|*changeme*|*CHANGE_ME*|*example.com*|*dummy*) die "$k still holds a placeholder value";; esac
done
for k in "${REQUIRED[@]}" FOUNDER_INITIAL_PASSWORD FOUNDER_PASSWORD_RECOVERY_ID EXECUTIVE_ACCOUNT_EMAIL APP_MAIL_REPLY_TO; do
  v="$(env_get "$k")"; [[ "$v" == *'$'* ]] && die "$k contains '\$' (Docker Compose would interpolate it). Write it as \$\$ or choose another value."
done
SITE="$(env_get SITE_ADDRESS)"; BASE="$(env_get APP_BASE_URL)"
[[ "$SITE" =~ ^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$ ]] || die "SITE_ADDRESS must be a plain host name like portal.mkhdigitalsolution.com (got: $SITE)"
[ "$BASE" = "https://$SITE" ] || die "APP_BASE_URL must be exactly https://$SITE (no trailing slash); got: $BASE"
JWT_BYTES=$(printf '%s' "$(env_get JWT_SIGNING_KEY)" | base64 -d 2>/dev/null | wc -c || echo 0)
[ "$JWT_BYTES" -ge 32 ] || die "JWT_SIGNING_KEY must be base64 of at least 32 random bytes (openssl rand -base64 48)"
DB_PW="$(env_get DB_PASSWORD)"
[ "${#DB_PW}" -ge 16 ] || die "DB_PASSWORD is shorter than 16 characters"
[ "$(env_get MAIL_PASSWORD | tr -d ' ' | wc -c)" -ge 16 ] || die "MAIL_PASSWORD does not look like a 16-character Gmail App Password"
[ "$(env_get APP_MAIL_FROM)" = "$(env_get MAIL_USERNAME)" ] || warn "APP_MAIL_FROM differs from MAIL_USERNAME; Gmail only sends as verified aliases"
[ -z "$(env_get FOUNDER_PASSWORD_RECOVERY_ID)" ] || warn "FOUNDER_PASSWORD_RECOVERY_ID is set: the break-glass password reset will run once at start"
ok "all ${#REQUIRED[@]} required values present and well-formed (values not shown)"

if [ "$SKIP_DNS" = 0 ]; then
  command -v getent >/dev/null || die "getent is missing (it is part of every Ubuntu/Debian base system); or use --skip-dns-check"
  DNS_IPS="$(getent ahostsv4 "$SITE" | awk '{print $1}' | sort -u | tr '\n' ' ')"
  [ -n "$DNS_IPS" ] || die "DNS: $SITE does not resolve yet. Create the A record (docs/DEPLOY.md, step 2) and wait a few minutes."
  MY_IPS=" $(hostname -I 2>/dev/null) $(curl -fsS4 --max-time 5 https://api.ipify.org 2>/dev/null || true) "
  MATCH=0; for ip in $DNS_IPS; do [[ "$MY_IPS" == *" $ip "* ]] && MATCH=1; done
  [ "$MATCH" = 1 ] || die "DNS: $SITE points to $DNS_IPS but this server is${MY_IPS}. Fix the A record first (HTTPS certificates are issued only when it matches)."
  ok "DNS: $SITE -> $DNS_IPS (this server)"
else
  warn "DNS check skipped"
fi

# ---------------------------------------------------------------------------------------------------------------
step "3/10 Docker Compose configuration"
"${C[@]}" config --quiet || die "docker compose rejected the configuration (see above)"
PUBLISHED="$("${C[@]}" config --format json | python3 -c 'import json,sys; c=json.load(sys.stdin); print(" ".join(f"{s}:{p.get(\"published\")}" for s,v in c["services"].items() for p in v.get("ports",[])))' 2>/dev/null || true)"
if [ -n "$PUBLISHED" ]; then
  for sp in $PUBLISHED; do [[ "$sp" == web:* ]] || die "service ${sp%%:*} publishes a port; only Caddy (web) may"; done
  ok "valid; only Caddy publishes ports ($PUBLISHED)"
else
  ok "valid"
fi
if [ "$CHECK_ONLY" = 1 ]; then printf '
%s%s== CHECK PASSED: configuration is ready to deploy (nothing was changed)%s
' "$B" "$G" "$N"; exit 0; fi

# ---------------------------------------------------------------------------------------------------------------
step "4/10 Existing data"
NEW_DB=1
if docker volume inspect mkh-agency-os_pgdata >/dev/null 2>&1; then
  NEW_DB=0
  ok "existing database volume found: this is an UPDATE (data is kept)"
  if [ -n "$("${C[@]}" ps -q postgres 2>/dev/null)" ]; then
    echo "   taking a backup before changing anything..."
    BACKUP_DIR="$BACKUP_DIR" ENV_FILE="$ENV_FILE" bash infra/scripts/backup.sh >/tmp/mkh-predeploy-backup.log 2>&1 \
      || { tail -20 /tmp/mkh-predeploy-backup.log; die "pre-update backup failed; nothing was changed"; }
    ok "pre-update backup: $(grep -o '/[^ ]*Z$' /tmp/mkh-predeploy-backup.log | tail -1 || tail -1 /tmp/mkh-predeploy-backup.log)"
  else
    warn "database container is not running; no pre-update backup possible (latest: $(ls -1d "$BACKUP_DIR"/20*Z 2>/dev/null | tail -1 || echo none))"
  fi
else
  ok "no database volume yet: FIRST deployment (a fresh database will be created)"
  FI="$(env_get FOUNDER_INITIAL_PASSWORD)"
  [ "${#FI}" -ge 12 ] \
    || die "FOUNDER_INITIAL_PASSWORD (12+ characters) is required on the first deployment to create the Founder account"
fi

# ---------------------------------------------------------------------------------------------------------------
step "5/10 Build images (first build takes several minutes)"
"${C[@]}" build --pull 2>&1 | tail -n 25 || die "image build failed (output above)"
ok "images built"

# ---------------------------------------------------------------------------------------------------------------
step "6/10 Caddy configuration"
"${C[@]}" run --rm --no-deps -T --entrypoint caddy web validate --config /etc/caddy/Caddyfile --adapter caddyfile >/tmp/mkh-caddy.log 2>&1 \
  || { tail -20 /tmp/mkh-caddy.log; die "Caddyfile is invalid"; }
ok "Caddyfile valid"

# ---------------------------------------------------------------------------------------------------------------
step "7/10 Database"
"${C[@]}" up -d postgres
wait_healthy() { # service timeout_seconds
  local cid s i; cid="$("${C[@]}" ps -q "$1")"
  for ((i=0; i<$2; i+=3)); do
    s="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$cid" 2>/dev/null || echo missing)"
    [ "$s" = healthy ] && return 0
    [ "$s" = unhealthy ] || [ "$s" = exited ] && return 1
    sleep 3
  done
  return 1
}
wait_healthy postgres 120 || { "${C[@]}" logs --tail 40 postgres; die "PostgreSQL did not become healthy"; }
DBU="$(env_get DB_USERNAME)"; DBN="$(env_get DB_NAME)"
# password login over TCP proves the role in the volume matches .env.prod (POSTGRES_* only apply to an EMPTY volume)
if ! "${C[@]}" exec -T -e PGPASSWORD="$DB_PW" postgres psql -h 127.0.0.1 -U "$DBU" -d "$DBN" -Atc 'select 1' >/dev/null 2>&1; then
  [ "$NEW_DB" = 0 ] && die "the existing database does not accept DB_USERNAME/DB_PASSWORD from .env.prod.
          PostgreSQL only uses POSTGRES_USER/POSTGRES_PASSWORD when the volume is first created, so changing them later has no effect.
          Put the ORIGINAL values back in .env.prod (or change the role's password inside the database). The volume was NOT touched."
  die "PostgreSQL rejected the credentials on a brand-new volume (see: ${C[*]} logs postgres)"
fi
ok "PostgreSQL healthy; $DBU can log in to $DBN with the configured password"

# ---------------------------------------------------------------------------------------------------------------
step "8/10 Start the application"
"${C[@]}" up -d --remove-orphans
echo "   waiting for the API (first start applies all database migrations)..."
wait_healthy backend 360 || { "${C[@]}" logs --tail 80 backend; die "the API did not become healthy (log above)"; }
ok "backend healthy"
wait_healthy web 120 || { "${C[@]}" logs --tail 40 web; die "Caddy did not become healthy"; }
ok "web (Caddy) healthy"

# ---------------------------------------------------------------------------------------------------------------
step "9/10 Verification"
SQL="select (select count(*) from flyway_schema_history where success)||' migrations, latest V'||(select max(version::int) from flyway_schema_history where success)||', founder accounts: '||(select count(*) from app_user where role='FOUNDER')"
DBSTATE="$("${C[@]}" exec -T postgres psql -U "$DBU" -d "$DBN" -Atc "$SQL")" || die "database query failed"
FAILED_MIG="$("${C[@]}" exec -T postgres psql -U "$DBU" -d "$DBN" -Atc "select count(*) from flyway_schema_history where not success")"
[ "$FAILED_MIG" = 0 ] || die "a database migration failed (flyway_schema_history has failed rows)"
[[ "$DBSTATE" == *"founder accounts: 1" ]] || die "expected exactly one Founder account; database reports: $DBSTATE"
ok "database: $DBSTATE"

HEALTH="$("${C[@]}" exec -T backend bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080; printf "GET /actuator/health HTTP/1.0\r\n\r\n" >&3; cat <&3' | tail -1)"
[[ "$HEALTH" == *'"UP"'* ]] || die "API health is not UP: $HEALTH"
ok "API health (internal): UP"

CURL=(curl -sS --max-time 10 --resolve "$SITE:443:127.0.0.1" --resolve "$SITE:80:127.0.0.1")
echo "   waiting for the HTTPS certificate (Let's Encrypt, usually < 1 minute)..."
TLS_OK=0
for i in $(seq 1 40); do "${CURL[@]}" -o /dev/null "https://$SITE/actuator/health" 2>/dev/null && { TLS_OK=1; break; }; sleep 5; done
[ "$TLS_OK" = 1 ] || { "${C[@]}" logs --tail 40 web; die "no valid HTTPS certificate for $SITE yet (Caddy log above). Usually DNS or ports 80/443 blocked by a firewall."; }
[[ "$("${CURL[@]}" "https://$SITE/actuator/health")" == *'"UP"'* ]] || die "https://$SITE/actuator/health is not UP"
ok "HTTPS valid; https://$SITE/actuator/health UP"
"${CURL[@]}" "https://$SITE/" | grep -q 'id="root"' || die "the frontend did not load at https://$SITE/"
ok "frontend served at https://$SITE/"
[ "$("${CURL[@]}" -o /dev/null -w '%{http_code}' "https://$SITE/api/v1/clients")" = 401 ] || die "protected API did not answer 401 without a token"
ok "protected API refuses anonymous requests (401)"
REDIR="$("${CURL[@]}" -o /dev/null -w '%{http_code}' "http://$SITE/")"
[[ "$REDIR" =~ ^30[178]$ ]] && ok "HTTP redirects to HTTPS ($REDIR)" || warn "HTTP returned $REDIR instead of a redirect"
for p in 5432 8080; do
  if ss -ltn 2>/dev/null | awk '{print $4}' | grep -qE "(^|:)$p$"; then warn "something on this host listens on port $p (not this stack; check your firewall)"; else ok "port $p not exposed on the host"; fi
done

# ---------------------------------------------------------------------------------------------------------------
step "10/10 Backup and isolated restore check"
mkdir -p "$BACKUP_DIR"
BACKUP_DIR="$BACKUP_DIR" ENV_FILE="$ENV_FILE" bash infra/scripts/backup.sh >/tmp/mkh-backup.log 2>&1 || { tail -20 /tmp/mkh-backup.log; die "backup failed"; }
LATEST="$(ls -1d "$BACKUP_DIR"/20*Z | tail -1)"
ENV_FILE="$ENV_FILE" bash infra/scripts/verify-backup.sh "$LATEST" >/tmp/mkh-verify.log 2>&1 || { tail -20 /tmp/mkh-verify.log; die "restore check of $LATEST failed"; }
ok "backup $LATEST restored into a throwaway database and checked: $(grep '^restored' /tmp/mkh-verify.log | cut -c13-)"
COMMIT="$(git -C "$ROOT" rev-parse --short HEAD 2>/dev/null || cat "$ROOT/RELEASE" 2>/dev/null || echo unknown)"
echo "$(date -u +%FT%TZ) deployed $COMMIT backup=$LATEST" >> "$BACKUP_DIR/deployments.log"

printf '\n%s%s== DEPLOYED: https://%s  (release %s)%s\n' "$B" "$G" "$SITE" "$COMMIT" "$N"
if [ "$NEW_DB" = 1 ]; then
  cat <<EOF
   First sign-in:  https://$SITE/login?role=admin
     email:    $(env_get FOUNDER_EMAIL)
     password: FOUNDER_INITIAL_PASSWORD in .env.prod (one-time; you must choose a new one after the e-mailed code)
   Then: Settings -> Email delivery -> "Send test email", and add the nightly backup (docs/DEPLOY.md, step 6).
EOF
fi
echo "   Status any time:  bash infra/status.sh"
