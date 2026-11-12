#!/usr/bin/env bash
# One-time preparation of a fresh Hostinger KVM 2 VPS (Ubuntu 22.04/24.04). Safe to re-run.
#   sudo bash infra/server-setup.sh
# Installs Docker Engine + Compose v2, opens only SSH/80/443 in the firewall, sets UTC, adds 2 GB swap,
# enables automatic security updates and creates /srv/backups. Touches no application data.
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "Run as root: sudo bash infra/server-setup.sh"; exit 1; }
. /etc/os-release
[ "${ID:-}" = ubuntu ] || [ "${ID:-}" = debian ] || echo "WARN: tested on Ubuntu/Debian; this is ${PRETTY_NAME:-unknown}"

echo "== packages"
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq ca-certificates curl git rsync ufw openssl unattended-upgrades python3 >/dev/null
if ! command -v docker >/dev/null || ! docker compose version >/dev/null 2>&1; then
  echo "== Docker Engine (official repository)"
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL "https://download.docker.com/linux/${ID}/gpg" -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/${ID} ${VERSION_CODENAME} stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update -qq
  apt-get install -y -qq docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin >/dev/null
fi
systemctl enable --now docker >/dev/null
echo "   $(docker --version); compose $(docker compose version --short)"

echo "== firewall (SSH, HTTP, HTTPS only)"
ufw allow OpenSSH >/dev/null; ufw allow 80/tcp >/dev/null; ufw allow 443/tcp >/dev/null; ufw allow 443/udp >/dev/null
ufw --force enable >/dev/null; ufw status | sed 's/^/   /'
echo "   note: Docker-published ports bypass ufw; this stack publishes only 80/443 (Caddy)."

echo "== timezone UTC"
timedatectl set-timezone UTC

echo "== swap"
if ! swapon --show | grep -q .; then
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile >/dev/null && swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  echo "   2 GB swap added"
else
  echo "   swap already present"
fi

echo "== automatic security updates"
dpkg-reconfigure -f noninteractive unattended-upgrades >/dev/null 2>&1 || true

echo "== backup folder"
mkdir -p /srv/backups && chmod 700 /srv/backups
echo "   /srv/backups"

echo; echo "Server ready. Next: put the project in /srv/mkh-agency-os, upload .env.prod there, then:  bash infra/deploy.sh"
