#!/usr/bin/env bash
# Trae los últimos cambios de la rama actual y reconstruye lo que haya cambiado.
set -euo pipefail
cd "$(dirname "$0")/.."
dc() { docker compose -f deploy/docker-compose.yml --env-file .env "$@"; }
deploy/respaldo.sh
git pull --ff-only
# Scripts que se pueden volver a ejecutar sobre una base existente
for s in base-datos/scripts/03_automatizacion.sql base-datos/scripts/04_datos_empresa.sql; do
  dc exec -T db psql -U captabot -d captabot -q -v ON_ERROR_STOP=1 < "$s"
done
dc up -d --build
docker image prune -f >/dev/null
dc ps
