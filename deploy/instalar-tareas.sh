#!/usr/bin/env bash
# Programa el respaldo diario y la depuración mensual con systemd. Ejecutar con sudo.
set -euo pipefail
raiz=$(cd "$(dirname "$0")/.." && pwd)
usuario=$(stat -c %U "$raiz")
tarea() {  # nombre, calendario, script, descripción
  cat > "/etc/systemd/system/$1.service" <<UNIDAD
[Unit]
Description=$4
After=docker.service
Requires=docker.service
[Service]
Type=oneshot
User=$usuario
ExecStart=$raiz/deploy/$3
UNIDAD
  cat > "/etc/systemd/system/$1.timer" <<UNIDAD
[Unit]
Description=$4
[Timer]
OnCalendar=$2
Persistent=true
[Install]
WantedBy=timers.target
UNIDAD
  systemctl daemon-reload
  systemctl enable -q --now "$1.timer"
}
# Horas en UTC (Perú es UTC-5)
tarea captabot-respaldo '*-*-* 08:00' respaldo.sh "Respaldo diario de CaptaBot"
tarea captabot-depurar  '*-*-01 08:15' depurar.sh "Borra prospectos sin contacto hace 12 meses"
systemctl list-timers 'captabot-*' --no-pager
