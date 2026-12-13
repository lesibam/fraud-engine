#!/usr/bin/env bash
# Backup the fraud Postgres database to backups/fraud-<timestamp>.sql (plain SQL, pg_dump).
# Config: POSTGRES_PORT (default 15432), BACKUP_DIR (default ./backups), COMPOSE_FILE (default compose.yaml)
# Restore: tools/scripts/restore.sh <file>
# NOTE: this is a local-dev safety net. Production needs managed PITR (WAL archiving) + off-site copies.
set -euo pipefail
cd "$(dirname "$0")/../.."

BACKUP_DIR="${BACKUP_DIR:-backups}"
mkdir -p "$BACKUP_DIR"
TS="$(date +%Y%m%d-%H%M%S)"
OUT="$BACKUP_DIR/fraud-$TS.sql"

echo "[backup] dumping database 'fraud' -> $OUT"
POSTGRES_PORT="${POSTGRES_PORT:-15432}" docker compose exec -T postgres \
  pg_dump -U fraud -d fraud --clean --if-exists > "$OUT"
echo "[backup] done: $(du -h "$OUT" | cut -f1)  sha256:"
shasum -a 256 "$OUT" 2>/dev/null || sha256sum "$OUT"
