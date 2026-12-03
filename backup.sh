#!/usr/bin/env bash
set -euo pipefail

mkdir -p backups
FILE="backups/flashtrade_$(date +%Y%m%d_%H%M%S).sql"
docker compose exec -T db pg_dump -U dev flashtrade > "$FILE"
echo "[备份完成] $FILE ($(du -h "$FILE" | cut -f1))"