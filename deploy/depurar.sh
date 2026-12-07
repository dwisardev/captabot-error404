#!/usr/bin/env bash
# Borra los prospectos sin contacto en los últimos 12 meses (política de privacidad). Sus notas e historial
# se borran en cascada. Último contacto = lo más reciente entre registro, cambio, seguimiento, nota o etapa.
#   depurar.sh            borra
#   depurar.sh --simular  solo cuenta cuántos borraría
#   depurar.sh --probar   comprueba la regla con datos ficticios y deshace todo (no borra nada)
set -euo pipefail
cd "$(dirname "$0")/.."
sql() { docker compose -f deploy/docker-compose.yml --env-file .env exec -T db \
  psql -U captabot -d captabot -v ON_ERROR_STOP=1 -qtA "$@"; }

VENCIDOS="GREATEST(p.creado_en, p.actualizado_en, p.seguimiento_cliente_en,
    (SELECT max(GREATEST(n.creado_en, n.editado_en)) FROM notas_seguimiento n WHERE n.prospecto_id = p.id),
    (SELECT max(h.cambiado_en) FROM historial_etapas h WHERE h.prospecto_id = p.id))
    < now() - interval '12 months'"
BORRAR="DELETE FROM prospectos p WHERE $VENCIDOS"

case "${1:-}" in
  --simular)
    echo "Se borrarían: $(echo "SELECT count(*) FROM prospectos p WHERE $VENCIDOS;" | sql)" ;;
  --probar)
    sql <<SQL
BEGIN;
INSERT INTO usuarios (nombre, correo, contrasena_hash) VALUES ('Prueba', 'prueba-depuracion@invalid.test', 'x');
INSERT INTO prospectos (nombre, telefono, servicio_interes, presupuesto, urgencia, puntaje, calificacion,
                        creado_en, actualizado_en)
SELECT n, '900000000', 'x', 0, 'BAJA', 0, 'FRIO', now() - antiguedad, now() - antiguedad
FROM (VALUES ('ZZ vencido', interval '13 months'), ('ZZ con nota reciente', interval '13 months'),
             ('ZZ reciente', interval '1 month')) AS d(n, antiguedad);
INSERT INTO notas_seguimiento (prospecto_id, usuario_id, contenido, creado_en)
SELECT p.id, u.id, 'x', now() - CASE p.nombre WHEN 'ZZ vencido' THEN interval '13 months' ELSE interval '1 day' END
FROM prospectos p, usuarios u
WHERE p.nombre IN ('ZZ vencido', 'ZZ con nota reciente') AND u.correo = 'prueba-depuracion@invalid.test';
$BORRAR;
SELECT CASE WHEN
    (SELECT string_agg(nombre, ',' ORDER BY nombre) FROM prospectos WHERE nombre LIKE 'ZZ %')
      = 'ZZ con nota reciente,ZZ reciente'
    AND (SELECT count(*) FROM notas_seguimiento n JOIN usuarios u ON u.id = n.usuario_id
         WHERE u.correo = 'prueba-depuracion@invalid.test') = 1
  THEN 'PRUEBA CORRECTA: borra el vencido y su nota; conserva los dos con contacto reciente'
  ELSE 'PRUEBA FALLIDA' END;
ROLLBACK;
SQL
    ;;
  "")
    n=$(echo "WITH b AS ($BORRAR RETURNING 1) SELECT count(*) FROM b;" | sql)
    echo "Prospectos borrados por antigüedad: $n" ;;
  *) echo "Uso: $0 [--simular|--probar]" >&2; exit 1 ;;
esac
