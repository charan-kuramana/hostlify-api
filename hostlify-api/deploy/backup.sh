#!/bin/sh
# Nightly backup of the database and uploaded files. Keeps 14 days locally; optionally copies off-server.
# Install:  chmod +x backup.sh && crontab -e  ->  30 2 * * * /opt/hostlify/hostlify-api/deploy/backup.sh >> /var/log/hostlify-backup.log 2>&1
# Off-server copy (free 10 GB): install rclone, `rclone config` a Backblaze B2 remote named "b2", set REMOTE below.
set -eu
cd "$(dirname "$0")"
DEST=${BACKUP_DIR:-/opt/hostlify/backups}
REMOTE=${REMOTE:-}            # e.g. b2:my-hostlify-backups
STAMP=$(date +%Y-%m-%d_%H%M)
COMPOSE="docker compose -f docker-compose.prod.yml --env-file .env"
mkdir -p "$DEST"

$COMPOSE exec -T db pg_dump -U hostlify -d hostlify --no-owner | gzip -9 > "$DEST/db_$STAMP.sql.gz"
$COMPOSE exec -T api tar -C /data -czf - uploads > "$DEST/uploads_$STAMP.tar.gz"

# A dump smaller than 1 KB means something went wrong
[ "$(wc -c < "$DEST/db_$STAMP.sql.gz")" -gt 1024 ] || { echo "$STAMP backup looks empty!"; exit 1; }

find "$DEST" -name '*.gz' -mtime +14 -delete
[ -n "$REMOTE" ] && rclone copy "$DEST" "$REMOTE" --max-age 26h
echo "$STAMP backup ok"
