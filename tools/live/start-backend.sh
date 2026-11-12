#!/usr/bin/env bash
# Starts the real backend jar on the local PostgreSQL for live verification (docs/07).
# Secrets are generated per run into $LIVE_DIR/secrets.env (outside the repository) and never committed.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LIVE_DIR="${LIVE_DIR:-/tmp/live}"
mkdir -p "$LIVE_DIR/storage"
if [ ! -f "$LIVE_DIR/secrets.env" ]; then
  {
    echo "JWT_SIGNING_KEY=$(head -c 48 /dev/urandom | base64 -w0)"
    echo "FOUNDER_INITIAL_PASSWORD=$(head -c 18 /dev/urandom | base64 -w0 | tr -d '/+=')Aa1!"
  } > "$LIVE_DIR/secrets.env"
  chmod 600 "$LIVE_DIR/secrets.env"
fi
set -a; . "$LIVE_DIR/secrets.env"; set +a
export APP_ENV=dev DB_URL="${DB_URL:-jdbc:postgresql://localhost:5432/mkh_live}" DB_USERNAME=mkh DB_PASSWORD="${DB_PASSWORD:-mkh_dev_only}"
export APP_BASE_URL=http://localhost:5173 APP_CORS_ALLOWED_ORIGINS=http://localhost:5173
export FOUNDER_EMAIL=founder@mkh.test FOUNDER_NAME="Mohammad Kashan Hamid" EXECUTIVE_ACCOUNT_EMAIL=ali@mkh.test
export APP_MAIL_ENABLED=true APP_MAIL_FROM=noreply@mkh.test MAIL_HOST=127.0.0.1 MAIL_PORT=1025 MAIL_USERNAME=sink MAIL_PASSWORD=sink-not-a-secret
export SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH=false SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE=false SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_REQUIRED=false
export FILE_STORAGE_LOCAL_ROOT="$LIVE_DIR/storage" SERVER_PORT="${SERVER_PORT:-8080}"
JB=/usr/lib/jvm/java-25-openjdk-amd64/bin/java; [ -x "$JB" ] || JB="${JAVA_BIN:-java}"
exec "$JB" -jar "$ROOT/backend/target/agency-os-1.0.0.jar"
