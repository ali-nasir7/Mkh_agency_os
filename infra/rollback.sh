#!/usr/bin/env bash
# Roll back the APPLICATION to an earlier release (git deployments):
#   bash infra/rollback.sh <git commit or tag>                     # code only; keeps the current database
#   bash infra/rollback.sh <git commit or tag> --restore <backup>  # code AND data back to a backup (destructive)
# Releases and their backups are listed in /srv/backups/deployments.log.
# Database migrations are forward-only: if the release you leave added a migration, the older code may refuse the
# newer schema; then use --restore with the backup taken just before that update (deploy.sh takes one automatically).
set -euo pipefail
cd "$(dirname "$0")/.."
REF="${1:?Usage: rollback.sh <git commit|tag> [--restore /srv/backups/<stamp>]}"
RESTORE=""
[ "${2:-}" = "--restore" ] && RESTORE="${3:?--restore needs a backup folder}"
if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "This copy was deployed from a release archive, not git. To roll back: extract the previous archive and redeploy:"
  echo "  tar xzf /srv/<previous archive>.tar.gz -C /tmp && rsync -a --delete --exclude .env.prod /tmp/mkh-agency-os/ $PWD/ && bash infra/deploy.sh"
  echo "  (add a data restore first if needed: bash infra/scripts/restore.sh /srv/backups/<stamp>)"
  exit 1
fi
git rev-parse --verify --quiet "$REF^{commit}" >/dev/null || { echo "Unknown release: $REF (git log --oneline shows the history)"; exit 1; }
[ -z "$(git status --porcelain --untracked-files=no)" ] || { echo "The project folder has local changes; refusing to switch releases."; exit 1; }

echo "Current release: $(git rev-parse --short HEAD); rolling back to: $(git rev-parse --short "$REF")"
git checkout --quiet "$REF"
if [ -n "$RESTORE" ]; then
  bash infra/scripts/restore.sh "$RESTORE"     # asks for the word RESTORE and takes a safety backup first
fi
bash infra/deploy.sh
echo "To return to the newest release later:  git checkout <your branch, e.g. main> && git pull && bash infra/deploy.sh"
