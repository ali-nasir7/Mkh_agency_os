# 08 - Deployment Guide

> **Deploying the portal? Use [DEPLOY.md](DEPLOY.md)**: it is the current, complete procedure (pre-generated `.env.prod`,
> `infra/deploy.sh`, DNS for `portal.mkhdigitalsolution.com`). This page keeps background notes; where they differ, DEPLOY.md wins.


Target (P-24): one Linux server (Ubuntu 24.04, 2 vCPU, 4 GB RAM is enough for the agency), Docker Compose, Caddy in front with automatic HTTPS. Files: `infra/docker-compose.prod.yml`, `backend/Dockerfile`, `frontend/Dockerfile`, `frontend/Caddyfile`.

> The images have not been built in the development workspace, because Docker Hub and Maven Central are blocked there (docs/07). Do the first deployment as a dry run on a staging host name.

## 1. Server preparation

```bash
# as root on the server
apt-get update && apt-get install -y docker.io docker-compose-v2 ufw
ufw allow OpenSSH && ufw allow 80 && ufw allow 443 && ufw enable
adduser --disabled-password deploy && usermod -aG docker deploy
```

Point a DNS A record (e.g. `os.mkhdigitalsolution.com`) at the server before starting. Caddy needs it to obtain the certificate.

## 2. Configuration

```bash
git clone <private repo> /srv/mkh-agency-os && cd /srv/mkh-agency-os
cp .env.production.example .env.prod && chmod 600 .env.prod
```

Fill in `.env.prod`. **Never commit it.** Spring Boot does not read it: Docker Compose interpolates it into the
containers' environment, and the compose file sets `SPRING_PROFILES_ACTIVE=prod` so `application-prod.yml` applies
(no secret defaults, OpenAPI off, health-only actuator). Keep comments on their own lines and avoid `$` in values
(write `$$`). Validate before starting:

```bash
docker compose -f infra/docker-compose.prod.yml --env-file .env.prod config --quiet
```

| Variable | Value |
|---|---|
| `APP_ENV` | `prod` (enables production checks: no secret capture, no OpenAPI, strict cookies) |
| `SITE_ADDRESS` | `os.mkhdigitalsolution.com` |
| `APP_BASE_URL` | `https://os.mkhdigitalsolution.com` (used in email links and the CSRF origin check) |
| `DB_PASSWORD` | `openssl rand -base64 32` |
| `JWT_SIGNING_KEY` | `openssl rand -base64 48` (rotating it signs everyone out) |
| `FOUNDER_EMAIL`, `FOUNDER_NAME` | Fixed at deployment (C-24) |
| `FOUNDER_INITIAL_PASSWORD` | Used **once** on an empty database, then must be changed at first sign-in. Remove it from `.env.prod` after the first start. |
| `EXECUTIVE_ACCOUNT_EMAIL` | Optional: the Executive account receives a setup link on first start |
| `APP_MAIL_ENABLED`, `MAIL_*`, `APP_MAIL_FROM` | Gmail SMTP with an app password (2-Step Verification required). Must be `true` in production because setup links are emailed. With `false` (dev only), emails are stored and readable under Settings → Email delivery. |

The application refuses to start if the JWT key is missing or shorter than 32 bytes, if `FOUNDER_EMAIL` is missing, or, in `prod`, if mail is off, secret capture is on, `APP_BASE_URL` is not `https://`, the `prod` profile is not active, CORS is not exactly the site origin, OpenAPI is enabled, or file storage is not an absolute path (StartupChecks). Any `${…}` without a value in `application-prod.yml` also stops startup.

## 3. First start

```bash
docker compose -f infra/docker-compose.prod.yml --env-file .env.prod up -d --build
docker compose -f infra/docker-compose.prod.yml --env-file .env.prod logs -f backend   # wait for "Started"
```

Flyway applies all migrations on start. Then:

1. Open `https://<SITE_ADDRESS>` and sign in as the Founder. Enter the email OTP, then change the password.
2. Settings → Company:
   - check the legal name and the signature name and title
   - check the default tax (0 %, C-07)
   - set the due days, validity days and retainer lead days
3. Settings → Bank accounts: confirm the HBL account and add USD/CAD/AED accounts if they are used.
4. Settings → Numbering: invoices continue from 211 (P-16).
5. Services: review the seeded brand-book catalogue and set prices.
6. Settings → Email delivery → "Send test email".
7. Invite the Executive and other employees from Team → Employees.
8. Remove `FOUNDER_INITIAL_PASSWORD` from `.env.prod`.

## 4. Updates

```bash
cd /srv/mkh-agency-os
bash infra/scripts/backup.sh                       # always first: migrations are forward-only
git pull
docker compose -f infra/docker-compose.prod.yml --env-file .env.prod config --quiet
docker compose -f infra/docker-compose.prod.yml --env-file .env.prod up -d --build
docker compose -f infra/docker-compose.prod.yml --env-file .env.prod ps     # backend must become "healthy"
```

## 5. Monitoring

- Health: `https://<SITE_ADDRESS>/actuator/health` returns `{"status":"UP"}` when the app and PostgreSQL are up. An SMTP outage does not make it DOWN (emails wait in the outbox and retry); watch Settings → Email delivery for that.
- Logs: `docker compose ... logs backend`. Logs carry request IDs and never contain passwords, tokens, OTPs or invitation links (GEN-08).
- Failed emails: Dashboard → Settings → Email delivery (dead and retrying counts).

## 6. Backups (do this before go-live)

The compose project is pinned to `mkh-agency-os`, so the volumes are always `mkh-agency-os_pgdata`, `mkh-agency-os_files`
and `mkh-agency-os_caddy_data`, whatever directory compose runs from.

```bash
bash infra/scripts/backup.sh                                   # -> /srv/backups/<UTC stamp>/{db.dump,files.tgz,SHA256SUMS}
bash infra/scripts/verify-backup.sh /srv/backups/<UTC stamp>   # restores into a throwaway DB, compares counts, drops it
```

Nightly (as the `deploy` user, `crontab -e`):

```
0 2 * * * cd /srv/mkh-agency-os && bash infra/scripts/backup.sh >> /srv/backups/backup.log 2>&1
```

Copy `/srv/backups` off the server (e.g. `rclone` to Google Drive or S3); 30 days are kept on the VPS. **Run
`verify-backup.sh` on a fresh backup before go-live and after every update.** Disaster recovery only (destroys current
data, asks for the word RESTORE, takes a safety backup first): `bash infra/scripts/restore.sh /srv/backups/<UTC stamp>`.

Invoices, payments, payslips and audit records are legal records: the database refuses to delete or change them once
issued, so the backups are what protects them from hardware loss.

## 6a. Hostinger KVM 2 sizing (2 vCPU, 8 GB RAM, 100 GB NVMe)

| Service | Limit | Notes |
|---|---|---|
| postgres | 2 GB | shared_buffers 512 MB, effective_cache_size 2 GB, work_mem 16 MB, max_connections 60, slow queries (>1 s) logged |
| backend | 3 GB | heap ≤ 70 % (~2.1 GB), exits on OutOfMemoryError so Docker restarts it; Hikari pool 15 |
| web (Caddy) | 256 MB | static SPA + TLS + reverse proxy |
| OS + page cache | ~2.7 GB | |

Logs rotate at 20 MB × 5 files per service. Health: the backend container is healthy only when `/actuator/health`
reports UP; Caddy starts after it. Disk: keep an eye on `/var/lib/docker` and `/srv/backups` (`df -h`); uploads are
capped at 500 MB per deliverable.

Add 2 GB of swap as a safety net (Hostinger images ship without):

```bash
fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile && echo '/swapfile none swap sw 0 0' >> /etc/fstab
```

Deploy with `git clone`/`git pull` (not by copying files from Windows): `.gitattributes` keeps shell scripts, Dockerfiles
and the Caddyfile in LF so they run on Linux.

## 7. Rollback

Restore the previous image tag (`git checkout <previous tag>` and rebuild), then restore the database dump taken before the update if a migration ran.
