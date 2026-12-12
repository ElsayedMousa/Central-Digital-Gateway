#!/usr/bin/env bash
# Restore a backup made by backup.sh.  STOP the service first:  systemctl stop gateway-backend
# Usage: restore.sh gateway-YYYYmmdd-HHMMSS.tar.gz        (WARNING: replaces current data)
set -euo pipefail
ARCHIVE="${1:?usage: restore.sh BACKUP.tar.gz}"; ENV_FILE="${ENV_FILE:-/etc/gateway/backend.env}"
[ -f "$ENV_FILE" ] && set -a && . "$ENV_FILE" && set +a
DATA_DIR="${DATA_DIR:-/var/lib/gateway}"; WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
read -r -p "This REPLACES the current data in $DATA_DIR and the database. Type YES: " a; [ "$a" = "YES" ] || exit 1
tar -C "$WORK" -xzf "$ARCHIVE"; mkdir -p "$DATA_DIR"
tar -C "$DATA_DIR" -xzf "$WORK/files.tar.gz"
[ -f "$WORK/server.key" ] && install -m 600 "$WORK/server.key" "$DATA_DIR/server.key"
if [ -f "$WORK/database.dump" ]; then
  rest="${DB_URL#jdbc:postgresql://}"; hostport="${rest%%/*}"; db="${rest#*/}"; db="${db%%\?*}"
  PGPASSWORD="${DB_PASSWORD:-}" pg_restore -h "${hostport%%:*}" -p "${hostport##*:}" -U "${DB_USER:-gateway}" -d "$db" --clean --if-exists "$WORK/database.dump"
elif [ -f "$WORK/database.sqlite" ]; then install -m 600 "$WORK/database.sqlite" "${DB_URL#jdbc:sqlite:}"
elif [ -f "$WORK/store.json" ]; then install -m 600 "$WORK/store.json" "$DATA_DIR/store.json"
fi
echo "restored. start the service:  systemctl start gateway-backend   then check:  curl https://YOUR-DOMAIN/api/v1/health"
