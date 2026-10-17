# Operación del servicio de conversaciones (spec 002)

Runbook para el servicio independiente (`conversation-service`). Desde la spec 011 el equipo lo atiende
desde «Conversaciones» del CRM (`/api/bandeja`); la bandeja aparte se retiró.
**No está desplegado.** Todo lo que sigue se ensayó en local con datos ficticios; la evidencia
está en `specs/Draft/002-chatbot-independiente/evidencia-recuperacion.md`.

## Piezas y dónde vive cada dato

| Pieza | Archivo | Datos propios |
| --- | --- | --- |
| Base PostgreSQL propia | `conversation-prod.compose.yaml` → `conversation-db` | conversaciones, mensajes, envíos, operadores, auditoría |
| API (webhook, `/v1` de la consola del CRM, integración) | `conversation-api` | ninguno; sin estado |
| Worker (turnos, envíos, sincronización) | `conversation-worker` | ninguno; leases en la base |
| TLS | `conversation-caddy` + `conversation.Caddyfile` (`DOMINIO_BOT`) | certificados en `conversation_caddy_data` |
| CRM Java | `deploy/compose.yaml` (aparte) | eventos, inscripciones, tickets, ficha comercial |

Fallo compartido: si ambos composes van en la **misma instancia**, perderla tumba los dos.
Los dos Caddy no pueden escuchar a la vez en 80/443 de la misma máquina: en ese caso se monta
una sola entrada (el bloque de `conversation.Caddyfile` se añade al Caddy del CRM) y ese Caddy
pasa a ser punto común. Recomendación: instancia propia para el servicio de conversaciones.

## Objetivos (SC-007)

- **RPO 15 min**: `respaldo-conversacion.sh` por cron cada 15 min a S3 (`pg_dump -Fc`).
- **RTO 60 min**: instancia nueva → compose → restaurar último respaldo → API lista.

## Restaurar

1. Detener el worker para que nada escriba: `docker compose -f conversation-prod.compose.yaml stop conversation-worker`.
2. Descargar el último respaldo: `aws s3 cp $CUBO_RESPALDO/<archivo>.dump /tmp/`.
3. Base vacía: `docker compose ... up -d conversation-db` y, si existe, recrear la base:
   `docker compose ... exec conversation-db dropdb -U $CONVERSATION_DB_USER renaser_conversation && ... createdb ...`.
4. `docker compose ... exec -T conversation-db pg_restore --no-owner -U $CONVERSATION_DB_USER -d renaser_conversation < /tmp/<archivo>.dump`.
5. `docker compose ... up -d` (corre `conversation-migrar`, luego API y worker). Comprobar `/health/ready`.
6. **Envíos inciertos**: lo que estaba `DESPACHANDO` al cortar queda `INCIERTO` y no se repite a
   ciegas; conciliar en la consola del CRM («Conversaciones», «Sin confirmar») antes de reenviar.
7. Mensajes entrantes entre el último respaldo y la caída: Meta reintenta el webhook durante
   horas; los que se perdieran del todo se recuperan del historial del CRM sólo si el número
   seguía en fase LEGADO/SOMBRA.

Ensayo local reproducible (datos ficticios, bases desechables):

```bash
conversation-service/.venv/bin/python conversation-service/tools/ensayo_restauracion.py --conversaciones 5000 --mensajes 20
```

## Fallos y qué hace el servicio

| Fallo | Comportamiento | Alerta / responsable |
| --- | --- | --- |
| CRM caído | Conversación, historial y FAQ siguen; operaciones comerciales quedan en cola durable con reintento y backoff; nunca se dice «inscrito» sin resultado del CRM | Cola `solicitud_negocio` PENDIENTE creciendo → responsable técnico |
| IA caída o sin presupuesto | Circuito abierto: respuestas por FAQ aprobada o derivación a humano; sin texto inventado | Alerta 80/100 % de presupuesto; panel de métricas |
| Canal (Meta) caído | Envío queda PENDIENTE/INCIERTO; no se duplica | Envíos INCIERTOS > 0 → operador de turno concilia |
| Base caída | `/health/ready` 503; el webhook responde error y Meta reintenta | Monitor de salud → responsable técnico |
| Worker detenido | La API sigue recibiendo y guardando; los turnos esperan | Pendientes sin procesar > 5 min |

Responsables y horarios: se cargan en el expediente de piloto (`specs/Draft/002-chatbot-independiente/piloto.md`).
Sin responsables asignados no hay piloto.
