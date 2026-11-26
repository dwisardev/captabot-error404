#!/usr/bin/env bash
# Configura y revisa el canal de WhatsApp de Meta (Cloud API, número de prueba) desde la terminal, con la Graph API.
# Lee WHATSAPP_TOKEN, WHATSAPP_APP_SECRET, WHATSAPP_VERIFY_TOKEN y WHATSAPP_PHONE_NUMBER_ID
# del archivo .env de la raíz. NUNCA imprime tokens ni claves.
# No envía ningún mensaje de WhatsApp.
#
# Uso:
#   asistente/meta/whatsapp-meta.sh revisar            Solo lectura: app, cuenta (WABA), números y webhook
#   asistente/meta/whatsapp-meta.sh webhook URL_NGROK  Registra el webhook (URL_NGROK/api/whatsapp/webhook) y suscribe «messages»
#   asistente/meta/whatsapp-meta.sh ayuda              Esta ayuda
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENV_ARCHIVO="$RAIZ/.env"
VERSION="${WHATSAPP_API_VERSION:-v26.0}"
GRAPH="https://graph.facebook.com/$VERSION"

# Lee una variable del .env sin ejecutar el archivo
var() { grep -E "^$1=" "$ENV_ARCHIVO" 2>/dev/null | head -1 | cut -d= -f2- | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' -e 's/^"\(.*\)"$/\1/'; }

TOKEN="$(var WHATSAPP_TOKEN)"
exigir_token() {
  [ -n "$TOKEN" ] || { echo "Falta WHATSAPP_TOKEN en .env (token temporal de «Configuración de la API» en Meta)."; exit 1; }
}

# GET con el token en la cabecera (no en la URL, para que no quede en historiales ni logs)
get() { curl -fsS -H "Authorization: Bearer $TOKEN" "$GRAPH/$1"; }
# Resume el error de Meta sin mostrar el token
fallo() { echo "Meta respondió con un error. Revisa que el token no haya vencido (dura 24 h)."; exit 1; }
json() { python3 -c "import sys,json;d=json.load(sys.stdin);$1"; }

revisar() {
  exigir_token
  echo "== Token: a qué app y cuenta pertenece =="
  DEBUG="$(curl -fsS -G -H "Authorization: Bearer $TOKEN" --data-urlencode "input_token=$TOKEN" "$GRAPH/debug_token")" || fallo
  echo "$DEBUG" | json "x=d['data'];print('app_id        :',x.get('app_id'));print('aplicación    :',x.get('application'));print('tipo de token :',x.get('type'));print('vigente       :',x.get('is_valid'));import datetime as t;e=x.get('expires_at');print('vence         :',t.datetime.fromtimestamp(e).isoformat() if e else 'no vence');print('permisos      :',', '.join(x.get('scopes',[])))"
  WABA="$(echo "$DEBUG" | json "
for g in d['data'].get('granular_scopes',[]):
    if g.get('scope')=='whatsapp_business_management' and g.get('target_ids'):
        print(g['target_ids'][0]);break")"
  if [ -z "$WABA" ]; then echo "No se encontró la cuenta de WhatsApp (WABA) en el token."; exit 1; fi
  echo "waba_id       : $WABA"
  echo
  echo "== Números de la cuenta (WABA) =="
  get "$WABA/phone_numbers?fields=id,display_phone_number,verified_name,quality_rating,code_verification_status,name_status" | json "
for n in d.get('data',[]):
    print('phone_number_id:',n.get('id'),'| número:',n.get('display_phone_number'),'| nombre:',n.get('verified_name'),'| calidad:',n.get('quality_rating'),'| estado:',n.get('code_verification_status'))
if not d.get('data'): print('(sin números)')" || fallo
  echo
  echo "== Apps suscritas a la cuenta (reciben los mensajes) =="
  get "$WABA/subscribed_apps" | json "
for a in d.get('data',[]):
    w=a.get('whatsapp_business_api_data',{});print('-',w.get('name') or a.get('id'),'| id:',w.get('id'))
if not d.get('data'): print('(ninguna: falta suscribir la app a la cuenta)')" || fallo
  APP_ID="$(echo "$DEBUG" | json "print(d['data'].get('app_id',''))")"
  SECRETO="$(var WHATSAPP_APP_SECRET)"
  echo
  echo "== Webhook de la app =="
  if [ -n "$SECRETO" ] && [ -n "$APP_ID" ]; then
    curl -fsS -G --data-urlencode "access_token=$APP_ID|$SECRETO" "$GRAPH/$APP_ID/subscriptions" | json "
for s in d.get('data',[]):
    print('objeto:',s.get('object'),'| callback:',s.get('callback_url'),'| activo:',s.get('active'),'| campos:',','.join(f['name'] for f in s.get('fields',[])))
if not d.get('data'): print('(sin webhook configurado)')" || fallo
  else
    echo "(falta WHATSAPP_APP_SECRET en .env para consultar el webhook)"
  fi
  echo
  echo "== Destinatarios permitidos =="
  echo "La Graph API no los lista. Se ven y se agregan en developers.facebook.com → tu app → WhatsApp → Configuración de la API → «Para»."
  [ -n "$(var WHATSAPP_PHONE_NUMBER_ID)" ] && echo "WHATSAPP_PHONE_NUMBER_ID en .env: definido" || echo "WHATSAPP_PHONE_NUMBER_ID en .env: vacío (cópialo de la sección «Números» de arriba)"
}

webhook() {
  exigir_token
  local base="${1:-}"
  [ -n "$base" ] || { echo "Uso: $0 webhook https://algo.ngrok-free.dev"; exit 1; }
  base="${base%/}"; base="${base%/api/whatsapp/webhook}"
  local url="$base/api/whatsapp/webhook"
  local verify secreto
  verify="$(var WHATSAPP_VERIFY_TOKEN)"; secreto="$(var WHATSAPP_APP_SECRET)"
  [ -n "$verify" ] || { echo "Falta WHATSAPP_VERIFY_TOKEN en .env."; exit 1; }
  [ -n "$secreto" ] || { echo "Falta WHATSAPP_APP_SECRET en .env (Configuración de la app → Básica → Clave secreta)."; exit 1; }
  DEBUG="$(curl -fsS -G -H "Authorization: Bearer $TOKEN" --data-urlencode "input_token=$TOKEN" "$GRAPH/debug_token")" || fallo
  APP_ID="$(echo "$DEBUG" | json "print(d['data'].get('app_id',''))")"
  WABA="$(echo "$DEBUG" | json "
for g in d['data'].get('granular_scopes',[]):
    if g.get('scope')=='whatsapp_business_management' and g.get('target_ids'):
        print(g['target_ids'][0]);break")"
  echo "La API debe estar corriendo con WHATSAPP_PROVEEDOR=meta: Meta pide el reto al registrar el webhook."
  echo "1. Registrando el webhook: $url (objeto whatsapp_business_account, campo messages)"
  curl -fsS -X POST "$GRAPH/$APP_ID/subscriptions" \
    --data-urlencode "access_token=$APP_ID|$secreto" \
    --data-urlencode "object=whatsapp_business_account" \
    --data-urlencode "callback_url=$url" \
    --data-urlencode "verify_token=$verify" \
    --data-urlencode "fields=messages" >/dev/null || { echo "Meta no pudo verificar el webhook: ¿la API y ngrok están activos y es WHATSAPP_PROVEEDOR=meta?"; exit 1; }
  echo "   Listo."
  if [ -n "$WABA" ]; then
    echo "2. Suscribiendo la app a la cuenta de WhatsApp (WABA) para recibir los mensajes"
    curl -fsS -X POST -H "Authorization: Bearer $TOKEN" "$GRAPH/$WABA/subscribed_apps" >/dev/null || fallo
    echo "   Listo."
  fi
  echo "Webhook configurado. Verifícalo con: $0 revisar"
}

case "${1:-ayuda}" in
  revisar) revisar ;;
  webhook) webhook "${2:-}" ;;
  *) sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//' ;;
esac
