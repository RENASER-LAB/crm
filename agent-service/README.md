# agent-service — Python 3.12 · FastAPI · LangGraph

Dueño: **P4**. Única carpeta que toca. No accede al esquema `crm`.
`src/event_agent/schemas.py` = espejo exacto de `contracts/openapi-agent.yaml` (hay tests que lo comprueban contra el YAML).

**No es el chatbot de WhatsApp.** Las conversaciones las atiende `conversation-service/` (specs/002).
Aquí viven las ayudas de IA que pide el CRM: flyers, revisión de landings, recordatorios como texto
libre, el resumen de una conversación para el equipo y el resumen de opiniones post-evento. El grafo
`chatbot` (`POST /agent/invoke`) y el de rescate `con_contexto` (`POST /agent/responder-con-contexto`)
eran del bot de Spring y se quitaron con él: ver `docs/limpieza-bot-antiguo.md` en la raíz del repo.

## Correr

```bash
cd agent-service
uv sync                                   # instala Python 3.12 + dependencias en .venv
cp ../.env.example .env                   # aquí (agent-service/.env, ignorado por git) y rellena DEEPSEEK_API_KEY
uv run uvicorn app:app --port 8000        # o: uv run python app.py (con reload)
curl localhost:8000/health
```

Sin clave de modelo el servicio **arranca igual**: cada ruta responde «no disponible» (`disponible=false`
o 503 según la ruta) y Spring usa su respaldo. `/health` dice `modelo_disponible: "falta DEEPSEEK_API_KEY"`.

Las claves van en `agent-service/.env` (lo ignora `agent-service/.gitignore`). Ojo: el `.gitignore` de la raíz **no** ignora `.env`; no pongas claves en `../.env` salvo que quien lo administre lo agregue. Prioridad de configuración: variables de entorno > `agent-service/.env` > `../.env`.

```bash
uv run pytest -q                          # sin red, sin clave
uv run python evals/flyer.py              # el redactor del flyer contra el modelo real
uv run langgraph dev                      # LangGraph Studio: cada grafo dibujado, paso a paso
```

## Rutas y grafos

| Ruta | Grafo (`langgraph.json`) | Quién la llama en el CRM |
|---|---|---|
| `POST /agent/redactar-flyer` | `redactar_flyer` | campañas: el flyer con IA |
| `POST /agent/corregir-flyer` | `corregir_flyer` | campañas: el chat del flyer |
| `POST /agent/revisar-landing` | `revisar_landing` | campañas: revisión de una landing |
| `POST /agent/redactar-mensaje` | `redactar_mensaje` | agenda: recordatorio o encuesta como texto libre |
| `POST /agent/conversacion/resumen` | `resumen` | consola: «Resumen con IA» de `/conversaciones` |
| `POST /agent/feedback/resumen` | `feedback` | resumen de opiniones post-evento (escribe en `vault/resumenes/`) |
| `POST /agent/bot/redactar` · `POST /agent/bot/flujos` | `redaccion` · `flujos` | **nadie desde el 14 oct**: eran de la pantalla `/bot` del bot de Spring. Se dejan hasta que Ricardo decida |

Ninguno guarda memoria entre llamadas (ya no hay checkpointer en Postgres: era del chatbot).

## Estructura

```
agent-service/
├── app.py                        punto de entrada (uvicorn app:app)
├── langgraph.json                registro de grafos para `langgraph dev` / Studio
├── evals/                        evaluación del redactor del flyer contra el modelo real
├── tests/                        dobles (redactores falsos, VaultEnMemoria): sin red
└── src/event_agent/
    ├── settings.py               env → objeto tipado; falla al arrancar si algo es inválido
    ├── schemas.py                espejo del contrato HTTP (la frontera con Spring)
    ├── llm.py                    fábrica de modelos: `AGENT_LLM_MODEL=proveedor:modelo`
    ├── knowledge.py              puerto `AlmacenResumenes` + adaptador `VaultMarkdown`
    ├── api/                      FastAPI: create_app() + rutas. Capa delgada, nunca un 500
    └── agents/
        ├── registry.py           ensamblado: settings → piezas → grafo (único lugar con "new")
        └── <agente>/             un paquete por agente, con la misma forma
```

## Decisiones que conviene conocer

- **Cada ruta tiene su presupuesto** (flyer 45 s, landing 45 s, mensaje libre ~3,5 s, consola 25 s) y Spring corta un poco después. Reintentos del SDK en 0.
- **Nunca un 500 hacia Spring.** Las rutas de la consola responden 422/503 con motivo; las demás, 200 con `disponible=false`.
- **DeepSeek con thinking apagado** (`llm.py`). Cambiar de proveedor es cambiar `AGENT_LLM_MODEL`.
- **`agent_app` no puede leer `crm`.** Lo impone `docker/init.sql`; el código ni lo intenta.

## LangSmith

Con `LANGSMITH_TRACING=true` y `LANGSMITH_API_KEY` en `agent-service/.env`, cada llamada aparece como un árbol en el proyecto `LANGSMITH_PROJECT`. **Los prompts llevan datos de personas** (nombres, mensajes): en producción, o se deja apagado, o se activa con `LANGSMITH_HIDE_INPUTS=true` y `LANGSMITH_HIDE_OUTPUTS=true`. Datos personales en un SaaS de terceros es tema de la Ley 29733 que citan los docs.

Cómo funciona LangGraph, contado con el grafo `chatbot` que ya no existe pero sigue siendo un buen ejemplo: [`docs/langgraph-explicado.md`](docs/langgraph-explicado.md). Qué se hizo cada día: [`docs/bitacora.md`](docs/bitacora.md).
