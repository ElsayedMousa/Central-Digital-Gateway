#!/usr/bin/env bash
# Daily backup of the Central Digital Gateway: database (or store.json) + uploaded files + audit log.
# Usage:  backup.sh /path/to/backups      Cron:  15 2 * * *  /opt/gateway/backup.sh /var/backups/gateway
# Reads DB_URL / DB_USER / DB_PASSWORD / DATA_DIR from /etc/gateway/backend.env (same file the service uses).
set -euo pipefail
DEST="${1:?usage: backup.sh DEST_DIR}"; KEEP_DAYS="${KEEP_DAYS:-14}"
ENV_FILE="${ENV_FILE:-/etc/gateway/backend.env}"
[ -f "$ENV_FILE" ] && set -a && . "$ENV_FILE" && set +a
DATA_DIR="${DATA_DIR:-/var/lib/gateway}"; STAMP="$(date +%Y%m%d-%H%M%S)"; WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
umask 077; mkdir -p "$DEST"
if [[ "${DB_URL:-}" == jdbc:postgresql://* ]]; then
  # jdbc:postgresql://host:port/db  ->  pg_dump
  rest="${DB_URL#jdbc:postgresql://}"; hostport="${rest%%/*}"; db="${rest#*/}"; db="${db%%\?*}"
  PGPASSWORD="${DB_PASSWORD:-}" pg_dump -h "${hostport%%:*}" -p "${hostport##*:}" -U "${DB_USER:-gateway}" -Fc "$db" > "$WORK/database.dump"
elif [[ "${DB_URL:-}" == jdbc:sqlite:* ]]; then
  sqlite3 "${DB_URL#jdbc:sqlite:}" ".backup '$WORK/database.sqlite'"
elif [ -f "$DATA_DIR/store.json" ]; then cp "$DATA_DIR/store.json" "$WORK/store.json"
fi
tar -C "$DATA_DIR" -czf "$WORK/files.tar.gz" --exclude=store.json --exclude=store.json.tmp --exclude=server.key . 
cp "$DATA_DIR/server.key" "$WORK/server.key" 2>/dev/null || true     # keep it: without it old sessions/signed data cannot be verified
tar -C "$WORK" -czf "$DEST/gateway-$STAMP.tar.gz" .
chmod 600 "$DEST/gateway-$STAMP.tar.gz"
find "$DEST" -name 'gateway-*.tar.gz' -mtime +"$KEEP_DAYS" -delete
echo "backup written: $DEST/gateway-$STAMP.tar.gz   (store it ALSO off-server; it contains the server key)"
