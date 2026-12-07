#!/usr/bin/env bash
# Completa el .env del servidor sin mostrar valores. Genera solo lo que falte, así se puede repetir.
# Uso: deploy/preparar-env.sh <dominio> <correo-del-administrador>
set -euo pipefail
cd "$(dirname "$0")/.."
[ $# -eq 2 ] || { echo "Uso: $0 <dominio> <correo-admin>" >&2; exit 1; }
touch .env && chmod 600 .env
valor() { grep -E "^$1=" .env | head -1 | cut -d= -f2-; }
poner() { sed -i "/^$1=/d" .env; printf '%s=%s\n' "$1" "$2" >> .env; }
falta() { [ -z "$(valor "$1")" ]; }
aleatorio() { openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | head -c "$1"; }

[ -z "$(tail -c1 .env)" ] || echo >> .env
falta DB_PASSWORD && poner DB_PASSWORD "$(aleatorio 32)"
falta CAPTABOT_API_KEY && poner CAPTABOT_API_KEY "$(aleatorio 40)"
falta TELEGRAM_CODIGO_VENTAS && poner TELEGRAM_CODIGO_VENTAS "$(aleatorio 16)"
falta ADMIN_PASSWORD && poner ADMIN_PASSWORD "$(aleatorio 20)"
poner DOMINIO "$1"
poner ADMIN_CORREO "$2"
poner CAPTABOT_URL_PUBLICA "https://$1"
poner CAPTABOT_CHAT_ORIGENES "https://dwisardev.github.io"
echo "Variables presentes en .env:"; grep -oE '^[A-Z_]+' .env | sort | tr '\n' ' '; echo
