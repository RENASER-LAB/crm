# agent-service — Python 3.12 · FastAPI · LangGraph

Dueño: **P4**. Única carpeta que toca. No accede al esquema `crm`.
`src/event_agent/schemas.py` = espejo exacto de `contracts/openapi-agent.yaml` (hay un test que lo comprueba contra el YAML).

## Correr

```bash
cd agent-service
uv sync                                   # instala Python 3.12 + dependencias en .venv
cp ../.env.example .env                   # aquí (agent-service/.env, ignorado por git) y rellena DEEPSEEK_API_KEY
docker compose -f ../docker-compose.yml up -d
uv run uvicorn app:app --port 8000        # o: uv run python app.py (con reload)
curl localhost:8000/health
```

Sin clave de modelo el servicio **arranca igual** y responde siempre `FUERA_DE_ALCANCE` (handoff): es la respuesta fija de "Hora 0". `/health` dice `modelo_disponible: "falta DEEPSEEK_API_KEY"`.

Las claves van en `agent-service/.env` (lo ignora `agent-service/.gitignore`). Ojo: el `.gitignore` de la raíz **no** ignora `.env`; no pongas claves en `../.env` salvo que quien lo administre lo agregue. Prioridad de configuración: variables de entorno > `agent-service/.env` > `../.env`.

```bash
uv run pytest -q                          # 39 pruebas, sin red, sin clave, < 1 s
uv run python evals/run.py                # 30 mensajes contra el modelo real: % de acierto
uv run python evals/run.py --langsmith    # + sube dataset y registra el experimento
uv run langgraph dev                      # LangGraph Studio: el grafo dibujado, paso a paso
```

## Estructura

```
agent-service/
├── app.py                        punto de entrada (uvicorn app:app)
├── langgraph.json                registro de grafos para `langgraph dev` / Studio
├── evals/                        dataset mensaje → intención + runner (local o LangSmith)
├── tests/                        dobles (ClasificadorFalso, VaultEnMemoria): sin red
└── src/event_agent/
    ├── settings.py               env → objeto tipado; falla al arrancar si algo es inválido
    ├── schemas.py                espejo del contrato HTTP (la frontera con Spring)
    ├── llm.py                    fábrica de modelos: `AGENT_LLM_MODEL=proveedor:modelo`
    ├── knowledge.py              puerto `Conocimiento` + adaptador `VaultMarkdown`
    ├── checkpointer.py           memoria por thread en Postgres (esquema langgraph) o RAM
    ├── api/                      FastAPI: create_app() + rutas. Capa delgada, nunca un 500
    └── agents/
        ├── registry.py           ensamblado: settings → piezas → grafo (único lugar con "new")
        ├── chatbot/              state · prompts · classifier · guards · responses · nodes · graph
        └── feedback/             state · prompts · analyst · nodes · graph
```

Mapa contra `docs/P4-agente-langgraph.md`: `state.py`, `graph.py`, `nodes.py`, `guards.py` viven en `agents/chatbot/`; `feedback.py` es el paquete `agents/feedback/`; `knowledge.py` y `schemas.py` son compartidos y quedan en la raíz del paquete. La razón: el servicio es un **motor de agentes** — cada agente es un paquete con la misma forma, y agregar uno no toca a los demás.

## El grafo chatbot

```
START → input_guard ─┬─(bloqueo)──────────────────────────► handoff ─┐
                     └─► clasificar → router ─┬─► conocimiento ─────┤
                                              ├─► accion ───────────┼─► output_guard → END
                                              ├─► feedback ─────────┤
                                              └─► handoff ──────────┘
```

| Nodo | Hace | Modelo |
|---|---|---|
| `input_guard` | vacío · > 1000 chars · sin letras · inyección · otro idioma ⇒ `bloqueo` | no |
| `clasificar` | salida estructurada `Clasificacion{intencion, confianza, dias_elegidos, motivo}`; error o confianza < 0.6 ⇒ `FUERA_DE_ALCANCE` | **sí** (única llamada) |
| `conocimiento` | horario/ubicación desde el **contexto de Spring** + `vault/faq/<slug>/` | no |
| `accion` | **propone** `acciones[]` (Spring valida y ejecuta) | no |
| `feedback` | agradece; el análisis real va por `/agent/feedback/resumen` | no |
| `handoff` | `respuesta=""`, `handoff=true` | no |
| `output_guard` | contrato + coherencia de acciones + **ningún número que no esté en contexto/vault** | no |

Todo el texto que va a WhatsApp nace en `responses.py` (plantillas). El modelo solo clasifica.

## Decisiones que conviene conocer

- **Respuesta de una acción reconoce, no afirma.** "Recibimos tu solicitud de cancelar" y no "te cancelé": P2 puede rechazar la acción.
- **Presupuesto en capas.** Modelo 3.5 s → grafo 4.5 s → Spring 5 s. Reintentos del SDK en 0: reintentar es salirse del presupuesto.
- **Tres redes de seguridad.** El nodo `clasificar` atrapa errores del modelo; la ruta HTTP atrapa cualquier error del grafo y el timeout; y `output_guard` atrapa respuestas inválidas. Ninguna llega a Spring como 500.
- **DeepSeek con thinking apagado.** Viene activado por defecto con `effort=high`; para clasificar un mensaje de WhatsApp es latencia sin beneficio (`llm.py`).
- **Cambiar de proveedor es cambiar una variable.** `AGENT_LLM_MODEL=anthropic:claude-opus-5` y listo (`langchain-anthropic` ya está instalado).
- **El estado guarda dicts, no objetos.** Los checkpoints deben poder leerse aunque cambie una clase.
- **`agent_app` no puede leer `crm`.** Lo impone `docker/init.sql`; el código ni lo intenta.

## LangSmith

Con `LANGSMITH_TRACING=true` y `LANGSMITH_API_KEY` en `agent-service/.env`, cada `POST /agent/invoke` aparece como un árbol (nodo por nodo, con el prompt y la salida cruda del modelo) en el proyecto `LANGSMITH_PROJECT`. Cada traza lleva `tags=[chatbot, <slug>]` y `metadata={evento, asistente_id}` (sin nombres ni teléfonos). **Pero el prompt sí contiene el mensaje y el nombre del asistente**: en producción, o se deja apagado, o se activa con `LANGSMITH_HIDE_INPUTS=true` y `LANGSMITH_HIDE_OUTPUTS=true` (quedan la estructura, los tiempos y los errores; no el contenido). Datos personales en un SaaS de terceros es tema de la Ley 29733 que citan los docs.

`evals/run.py --langsmith` crea el dataset `renaser-chatbot-intenciones` a partir de `evals/intenciones.jsonl` y registra un experimento con dos evaluadores: intención correcta y handoff coherente. Comparar dos experimentos (p. ej. `deepseek-flash` vs `deepseek-v4-pro`, o dos versiones del prompt) es la forma de decidir con datos y no con impresiones.

Cómo funciona todo esto, contado con ejemplos: [`docs/langgraph-explicado.md`](docs/langgraph-explicado.md). Qué se hizo cada día, decisiones, cómo crece y qué falta: [`docs/bitacora.md`](docs/bitacora.md).
