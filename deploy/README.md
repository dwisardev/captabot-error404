# CaptaBot en la máquina virtual

Todos los comandos se ejecutan en el servidor, desde `~/captabot`.

| Tarea | Comando |
|---|---|
| Estado | `docker compose -f deploy/docker-compose.yml --env-file .env ps` |
| Logs | `docker compose -f deploy/docker-compose.yml --env-file .env logs -f --tail 100 api` (o `panel`, `caddy`, `db`) |
| Actualizar tras un push | `deploy/actualizar.sh` |
| Respaldar ahora | `deploy/respaldo.sh` (quedan en `~/respaldos`, 7 días) |
| Depuración de 12 meses | `deploy/depurar.sh --probar`, `deploy/depurar.sh --simular` |
| Tareas programadas | `systemctl list-timers 'captabot-*'` |

El `.env` del servidor no está en Git y tiene permisos 600.
