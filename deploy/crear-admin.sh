#!/usr/bin/env bash
# Crea el administrador del panel con ADMIN_CORREO y ADMIN_PASSWORD del .env. No muestra la contraseña.
set -euo pipefail
cd "$(dirname "$0")/.."
valor() { grep -E "^$1=" .env | head -1 | cut -d= -f2-; }
cuerpo() {
  printf '{"nombre":"Administrador","correo":"%s","contrasena":"%s","rol":"ADMINISTRADOR"}' \
    "$(valor ADMIN_CORREO)" "$(valor ADMIN_PASSWORD)"
}
codigo=$(cuerpo | curl -s -o /dev/null -w '%{http_code}' -X POST "https://$(valor DOMINIO)/api/usuarios" \
  -H 'Content-Type: application/json' --data-binary @- \
  -K <(printf 'header = "X-API-Key: %s"\n' "$(valor CAPTABOT_API_KEY)"))
case "$codigo" in
  200|201) echo "Administrador creado" ;;
  409) echo "El administrador ya existía" ;;
  *) echo "No se pudo crear (HTTP $codigo)" >&2; exit 1 ;;
esac
