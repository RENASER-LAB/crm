# renaser-crm

CRM de seguimiento de asistentes a eventos por WhatsApp. Monorepo:

| Carpeta | Qué es | Dueño |
|---|---|---|
| `src/` (raíz) | Backend Spring Boot 4.1 · Java 25 · Maven · Modulith | P1 + P2 por paquete (ver README de cada módulo) |
| `conversation-service/` | **El chatbot de WhatsApp** (Python): conversa, capta, inscribe y entrega entradas; se integra con el CRM por `conversationclient` (specs/002) | — |
| `agent-service/` | Ayudas de IA del CRM (flyers, landings, recordatorios, resumen de conversaciones) · FastAPI · LangGraph. No es el chatbot | P4 |
| `crm-ui/` | Consola (también atiende las conversaciones del chatbot, specs/011) y escáner · Angular | P3 |
| `contracts/` | **Fuente de verdad de la unión**: OpenAPI, eventos, plantillas, token, vault | P2 (cambios con aprobación del consumidor) |
| `vault/` | Configuración y conocimiento en Markdown | estructura P2 · contenido marketing |
| `docs/` | Plan, investigación y tareas por persona | — |

Empieza por `docs/13-plan-integracion.md` y tu archivo `docs/P<n>-*.md`.

**El chatbot es `conversation-service/`.** El CRM ya no tiene bot propio: el «bot de Spring» (menú,
captación, inscripción por chat, pantalla `/bot`) se quitó el 14 oct 2026. Qué se quitó, qué se quedó
y qué pasa con `encender-chatbot.sh retorno`: [`docs/limpieza-bot-antiguo.md`](docs/limpieza-bot-antiguo.md).

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Con la app arriba, la API está documentada y se puede probar desde el navegador en [`/docs`](http://localhost:8080/docs) (Scalar sobre `contracts/openapi-crm.yaml`, servido en `/openapi.yaml`).

## Lista de despliegue de la spec 044 (grupos, clases y testimonios)

Todo nace apagado (`deploy/env.ejemplo`): `CONVERSATION_PUBLICADOR_MODO`, `CONVERSATION_LECCIONES_MODO`, `CONVERSATION_TESTIMONIOS_MODO` y, en el CRM,
`campana.publicador_asistido`, `campana.lecciones_activas` y `marca.pedir_testimonios`. Antes de encender los testimonios:

- **IAM:** agrega `s3:DeleteObject` al rol de la instancia para `marcas/*/testimonios/*`; sin él no se borran los videos de quien retiró su permiso
  ([`docs/16-despliegue-ec2-cli.md`](docs/16-despliegue-ec2-cli.md)).
- Migraciones V75 y V76 (solo agregan tablas y columnas).
- Plantillas de Meta: las del inventario de `conversation-service/.../mensajes-automaticos.json`.
