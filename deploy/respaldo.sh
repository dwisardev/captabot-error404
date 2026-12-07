#!/usr/bin/env bash
# Respaldo diario de la base con pg_dump. Conserva 7 días en ~/respaldos.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
destino="$HOME/respaldos"
mkdir -p "$destino"
archivo="$destino/captabot-$(date +%F).sql.gz"
docker compose -f deploy/docker-compose.yml --env-file .env exec -T db \
  pg_dump -U captabot -d captabot | gzip > "$archivo.parcial"
mv "$archivo.parcial" "$archivo"
find "$destino" -name 'captabot-*.sql.gz' -mtime +6 -delete
echo "Respaldo guardado: $archivo ($(du -h "$archivo" | cut -f1))"
