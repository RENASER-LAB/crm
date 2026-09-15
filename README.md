# renaser-crm

CRM de seguimiento de asistentes a eventos por WhatsApp. Monorepo:

| Carpeta | Qué es | Dueño |
|---|---|---|
| `src/` (raíz) | Backend Spring Boot 4.1 · Java 25 · Maven · Modulith | P1 + P2 por paquete (ver README de cada módulo) |
| `agent-service/` | Servicio de agente Python · FastAPI · LangGraph | P4 |
| `crm-ui/` | Consola y escáner · Angular | P3 |
| `contracts/` | **Fuente de verdad de la unión**: OpenAPI, eventos, plantillas, token, vault | P2 (cambios con aprobación del consumidor) |
| `vault/` | Configuración y conocimiento en Markdown | estructura P2 · contenido marketing |
| `docs/` | Plan, investigación y tareas por persona | — |

Empieza por `docs/13-plan-integracion.md` y tu archivo `docs/P<n>-*.md`.

```bash
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Con la app arriba, la API está documentada y se puede probar desde el navegador en [`/docs`](http://localhost:8080/docs) (Scalar sobre `contracts/openapi-crm.yaml`, servido en `/openapi.yaml`).
