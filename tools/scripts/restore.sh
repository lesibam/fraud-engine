#!/usr/bin/env bash
# Restore a backup.sh dump into the fraud database.
# Usage: tools/scripts/restore.sh backups/fraud-<timestamp>.sql
# Config: POSTGRES_PORT (default 15432), TARGET_DB (default fraud)
# DANGER: overwrites TARGET_DB contents (dumps are created with --clean --if-exists).
# Requires explicit confirmation: RESTORE_CONFIRM=yes
set -euo pipefail
cd "$(dirname "$0")/../.."

FILE="${1:-}"
[ -n "$FILE" ] || { echo "usage: restore.sh <backup.sql>" >&2; exit 2; }
[ -f "$FILE" ] || { echo "no such file: $FILE" >&2; exit 2; }
TARGET_DB="${TARGET_DB:-fraud}"
if [ "${RESTORE_CONFIRM:-}" != "yes" ]; then
  echo "Refusing to restore into '$TARGET_DB' without RESTORE_CONFIRM=yes (destructive)." >&2
  exit 2
fi

echo "[restore] into database '$TARGET_DB' from $FILE"
POSTGRES_PORT="${POSTGRES_PORT:-15432}" docker compose exec -T postgres \
  psql -U fraud -d "$TARGET_DB" -v ON_ERROR_STOP=0 < "$FILE" > /tmp/restore-out.log 2>&1 || true
tail -5 /tmp/restore-out.log
echo "[restore] done (see /tmp/restore-out.log); verify with: tools/scripts/run-e2e.sh --skip-kafka"
