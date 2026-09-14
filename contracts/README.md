# contracts/ — fuente de verdad de la unión

Dueño: **P2**. Ningún cambio se mergea sin aprobación del **consumidor** del contrato afectado.

| Archivo | Provee | Consume |
|---|---|---|
| `openapi-crm.yaml` | P2 | P3 (UI), landing |
| `openapi-agent.yaml` | P4 | P1 (`agentclient/`) |
| `events.md` | P1 y P2 | P1 y P2 |
| `templates.md` | P1 | P1 `scheduling/`, P2 |
| `ticket-format.md` | P2 | P3 (escáner) |
| `vault-schema.md` | P2 | P1 `scheduling/`, P4 |

`crm-ui/src/app/core/api/` se **genera** desde `openapi-crm.yaml`. `agent-service/src/event_agent/schemas.py` es el espejo exacto de `openapi-agent.yaml`.
