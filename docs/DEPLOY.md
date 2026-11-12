# Deploying MKH Agency OS to portal.mkhdigitalsolution.com

Target: Hostinger KVM 2 (2 vCPU, 8 GB RAM, 100 GB NVMe), Ubuntu 24.04. Stack: PostgreSQL 16 + Spring Boot API +
React app served by Caddy, which also obtains and renews the HTTPS certificate. Only Caddy is reachable from the
internet (ports 80/443). The company website at `mkhdigitalsolution.com` / `www` is not touched.

Everything is pre-configured. **`.env.prod`** (on the developer PC, git-ignored) already holds every production value:
fresh database password, JWT key and Founder one-time password, the domain, and the Gmail account (login verified).
Nothing in the project needs editing.

## What you need on deployment day

| Item | Where it is used |
|---|---|
| The VPS public IPv4 address (Hostinger panel → VPS → Overview) | DNS record (step 2) and the upload commands |
| Access to the DNS zone of `mkhdigitalsolution.com` | Step 2 |
| `.env.prod` from the developer PC (project root) | Uploaded in step 3 |

That is all. If `deploy.sh` finds a problem it stops and says exactly what to fix.

---

## 1. Prepare the server (once)

```bash
ssh root@<VPS_IP>
mkdir -p /srv/mkh-agency-os
```

## 2. DNS: one record

In the DNS zone of `mkhdigitalsolution.com` (where the domain's nameservers point: Hostinger hPanel → Domains →
DNS / Nameservers, or your registrar), **add**:

| Type | Name | Value | TTL |
|---|---|---|---|
| `A` | `portal` | `<VPS_IP>` | 300 |

- Do **not** change the existing `@` (root), `www`, `MX` or `TXT` records: the website and e-mail keep working.
- Only if the VPS has IPv6 *and* you want it: also an `AAAA` `portal` → the VPS IPv6. Otherwise add no AAAA record.
- If the zone has `CAA` records, one must allow `letsencrypt.org` (no CAA records at all is also fine).
- Check (from any PC, after a few minutes): `nslookup portal.mkhdigitalsolution.com` must answer `<VPS_IP>`.

## 3. Upload the project and `.env.prod`

**Option A, GitHub (recommended: easiest updates and rollbacks).** Push the repository to a private GitHub repo
once, then on the VPS:

```bash
git clone <your private repo URL> /srv/mkh-agency-os
```

**Option B, without GitHub.** On the developer PC, in the project folder:

```bash
python infra/package.py          # creates ../mkh-agency-os-release-<stamp>.tar.gz (secret-free, Linux line endings)
scp ../mkh-agency-os-release-<stamp>.tar.gz root@<VPS_IP>:/srv/
ssh root@<VPS_IP> "tar xzf /srv/mkh-agency-os-release-<stamp>.tar.gz -C /srv"
```

**Both options:** upload the production configuration (from the project folder on the PC):

```bash
scp .env.prod root@<VPS_IP>:/srv/mkh-agency-os/.env.prod
```

## 4. Install Docker and harden the server (once)

```bash
cd /srv/mkh-agency-os
sudo bash infra/server-setup.sh     # Docker + Compose, firewall (22/80/443 only), UTC, 2 GB swap, auto security updates
```

## 5. Deploy

```bash
cd /srv/mkh-agency-os
bash infra/deploy.sh --check        # optional dry run: validates .env.prod, DNS and the compose file; changes nothing
bash infra/deploy.sh                # THE deployment command
```

`deploy.sh` checks the prerequisites and `.env.prod` (every value, format, secrets strength, DNS → this server),
validates Compose and Caddy, builds the images (first time ~5–10 minutes), creates the database, starts everything,
waits for the health checks, then verifies:

- database: all migrations applied (V1–V14), exactly one Founder account
- API health, HTTPS certificate, frontend, anonymous API refused (401), HTTP → HTTPS redirect, no exposed DB/API ports
- a backup is taken and **restored into a throwaway database** to prove it is usable

It ends with `DEPLOYED: https://portal.mkhdigitalsolution.com` or stops at the first failure with the reason.

**First sign-in:** `https://portal.mkhdigitalsolution.com/login?role=admin`, e-mail `kashanmuhammad391@gmail.com`,
password = `FOUNDER_INITIAL_PASSWORD` from `.env.prod`. A code is e-mailed; then the app requires a new password.
Afterwards: Settings → Email delivery → **Send test email**. The Executive (`alinasir.cse@gmail.com`) receives a
setup link automatically.

## 6. Nightly backups (once)

```bash
crontab -e
# add this line:
0 2 * * * cd /srv/mkh-agency-os && bash infra/scripts/backup.sh >> /srv/backups/backup.log 2>&1
```

Backups (`/srv/backups/<UTC stamp>/db.dump`, `files.tgz`, `SHA256SUMS`) cover the database **and** every uploaded or
generated file (invoices, quotations, credit notes, payslips, deliverables). 30 days are kept. Copy them off the
server regularly (e.g. `scp -r root@<VPS_IP>:/srv/backups ./`, or rclone to Google Drive).

---

## Everyday commands (on the VPS, in `/srv/mkh-agency-os`)

| Task | Command |
|---|---|
| Status and health | `bash infra/status.sh` |
| Update to a new version (GitHub) | `git pull && bash infra/deploy.sh` |
| Update to a new version (archive) | upload the new archive, then `tar xzf /srv/<archive> -C /tmp && rsync -a --delete --exclude .env.prod /tmp/mkh-agency-os/ /srv/mkh-agency-os/ && bash infra/deploy.sh` |
| Backup now | `bash infra/scripts/backup.sh` |
| Prove a backup restores (isolated, safe) | `bash infra/scripts/verify-backup.sh /srv/backups/<stamp>` |
| Restore database + files (disaster recovery, destructive) | `bash infra/scripts/restore.sh /srv/backups/<stamp>` |
| Logs (live) | `docker compose -f infra/docker-compose.prod.yml --env-file .env.prod logs -f --tail 200 backend` (or `web`, `postgres`) |
| Restart the app | `docker compose -f infra/docker-compose.prod.yml --env-file .env.prod restart backend web` |
| Roll back (GitHub) | `bash infra/rollback.sh <commit>` (code) or `bash infra/rollback.sh <commit> --restore /srv/backups/<stamp>` (code + data) |
| Roll back (archive) | re-extract the previous archive as in "Update (archive)", then `bash infra/deploy.sh` |

Every update takes a backup **before** changing anything; releases and their backups are listed in
`/srv/backups/deployments.log`. Migrations are forward-only: if a rollback crosses a release that added a migration,
use the `--restore` form with the backup taken just before that update.

## Safety guarantees

- Nothing ever runs `docker compose down -v`, removes volumes or drops the database. Data lives in the volumes
  `mkh-agency-os_pgdata`, `mkh-agency-os_files`, `mkh-agency-os_caddy_data` and survives rebuilds and updates.
- PostgreSQL creates its user only on the **first** start of an empty volume. If `DB_USERNAME`/`DB_PASSWORD` are
  later changed in `.env.prod`, `deploy.sh` stops with an explanation instead of touching the database.
- `restore.sh` asks for the word `RESTORE` and takes a safety backup first.
- Secrets live only in `.env.prod` (mode 600) on the VPS and the developer PC; never in Git, images or logs.

## Resource sizing (KVM 2)

postgres ≤ 2 GB (shared_buffers 512 MB, max_connections 60), backend ≤ 3 GB (heap ≈ 2.1 GB, Hikari pool 15),
Caddy ≤ 256 MB; about 2.7 GB stay free for the OS and page cache, plus 2 GB swap. Logs rotate at 20 MB × 5 per
service. All containers restart automatically and run with `no-new-privileges`; the API runs as a non-root user with
no Linux capabilities. Server and application time zone: UTC.
