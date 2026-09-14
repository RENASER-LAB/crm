# Persona 4 — Servicio de agente (LangGraph)

**Eres dueño de que el sistema entienda lo que le escriben y sepa cuándo callarse.** Solo Python. No abres el proyecto Java.

**Carpeta:** `agent-service/` completa. Esquema `langgraph` en Postgres (usuario `agent_app`, **sin acceso a `crm`**).

## Contratos

| Provees | Consumes |
|---|---|
| `contracts/openapi-agent.yaml` — `schemas.py` es su espejo exacto | `vault/faq/<slug>/*.md` y `vault/eventos/<slug>.md` (solo lectura) |
| Escribes `vault/resumenes/<slug>/*.md` | |

**No consultas la base del CRM.** Spring te manda todo en el contexto. **No ejecutas acciones:** las propones y Spring valida.

## Hora 0
- [ ] `app.py` con `POST /agent/invoke` devolviendo respuesta fija `{intencion: FUERA_DE_ALCANCE, respuesta: "", acciones: [], handoff: true, confianza: 1.0}` y `GET /health`. **Súbelo primero**: P1 necesita algo a qué llamar
- [ ] `schemas.py` (Pydantic v2) espejo de `openapi-agent.yaml`; test que valida el JSON de ejemplo del contrato

## Día 1 — 14 sep
- [ ] `state.py`: estado tipado del grafo (request, intención, contexto, respuesta, acciones, handoff)
- [ ] `graph.py`: `input_guard → clasificar → router → output_guard → resultado`
- [ ] `guards.py`: input (longitud, idioma, patrones de inyección) · output (intención ∈ lista, sin datos que no vengan del contexto/vault, respuesta vacía si handoff)
- [ ] `nodes.py`: `clasificar` con salida estructurada a la **lista cerrada** (`claude-opus-5`, SDK `anthropic`). Sin categoría "otros": lo que no encaja es `FUERA_DE_ALCANCE`
- [ ] `nodo_handoff`

**CP1 18:00:** `/agent/invoke` responde en < 5 s y `FUERA_DE_ALCANCE` para "¿me recomiendas un restaurante?".

## Día 2 — 15 sep
- [ ] `knowledge.py`: lee `vault/faq/<slug>/` por `intencion`; `nodo_conocimiento` responde horario/ubicación **solo** con lo que viene del contexto o del vault
- [ ] `nodo_accion`: `CONFIRMAR_ASISTENCIA`, `CANCELAR_ASISTENCIA`, `REENVIAR_QR`, `SOLICITAR_BAJA`, `ELEGIR_DIAS` → `acciones[]` (propone, no ejecuta)
- [ ] `output_guard` completo
- [ ] Checkpointer Postgres (`PostgresSaver`) en esquema `langgraph`, `thread_id` del request
- [ ] `feedback.py`: `POST /agent/feedback/resumen` → temas + sentimiento + `resumen_md`, escribe `vault/resumenes/<slug>/<fecha>.md`. Aquí el modelo **sí** es libre: va a una nota, no a WhatsApp
- [ ] Prueba de punta a punta con P1

**Punto de corte — 13:00:** si el clasificador no está fino, congelas. Spring usa fallback y se muestra lo que exista.

## Fuera del 16
Herramientas que consulten a Spring · subgrafos · varios agentes · memoria entre eventos · evals · LangSmith.

## Trampas
Dejar que el modelo redacte libre (política de Meta ene-2026) · una categoría "otros" · responder un horario que no vino en el contexto · leer el esquema `crm` · ejecutar acciones tú mismo · romper el espejo `schemas.py` ↔ OpenAPI.

## Terminado cuando
1. El servicio responde aunque el grafo falle · 2. "¿dónde es?" devuelve la sede **que mandó Spring** · 3. "¿me recomiendas un restaurante?" ⇒ `FUERA_DE_ALCANCE` · 4. "ya no voy a poder ir" **propone** cancelar y no cancela · 5. Dos mensajes seguidos comparten `thread_id` · 6. `schemas.py` valida el ejemplo del contrato.
