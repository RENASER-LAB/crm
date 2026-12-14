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
| `POST /agent/analisis-proyecto` | `analisis_proyecto` | agentes (spec 028): el reporte semanal de un proyecto, sobre cifras que calcula Spring |
| `POST /agent/analisis-contenido` | `analisis_contenido` | redes (spec 050): por qué unas publicaciones de una cuenta funcionaron mejor que otras, sobre cifras que calcula el CRM |
| `POST /agent/conversacion/resumen` | `resumen` | consola: «Resumen con IA» de `/conversaciones` |
| `POST /agent/feedback/resumen` | `feedback` | resumen de opiniones post-evento (escribe en `vault/resumenes/`) |
| `POST /agent/bot/redactar` · `POST /agent/bot/flujos` | `redaccion` · `flujos` | **nadie desde el 14 oct**: eran de la pantalla `/bot` del bot de Spring. Se dejan hasta que Ricardo decida |

Ninguno guarda memoria entre llamadas (ya no hay checkpointer en Postgres: era del chatbot).

## Estructura

```
agent-service/
├── app.py                        punto de entrada (uvicorn app:app)
├── langgraph.json                registro de grafos para `langgraph dev` / Studio
├── evals/                        evaluaciones contra el modelo real (flyer; analisis_proyecto)
├── tests/                        dobles (redactores falsos, VaultEnMemoria): sin red
└── src/event_agent/
    ├── settings.py               env → objeto tipado; falla al arrancar si algo es inválido
    ├── schemas.py                espejo del contrato HTTP (la frontera con Spring)
    ├── llm.py                    fábrica de modelos: `AGENT_LLM_MODEL=proveedor:modelo`
    ├── proveedores/              puerto `ProveedorIA` y sus adaptadores: suscripción de ChatGPT (Codex), clave de API, falso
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

## Analista de proyecto y sus proveedores (spec 028)

`POST /agent/analisis-proyecto` (contrato en `contracts/openapi-agent.yaml`) redacta el reporte semanal de un alcance con
las cifras que Spring YA calculó; el agente no consulta nada. Responde markdown corto (máximo 1200 caracteres: lo que pasó,
lo que preocupa, una acción). **Guardarraíl:** si el texto trae un número que no está en `cifras`/`desglose` (ni es una fecha
del período), si un proyecto `GRATIS` habla de ingresos o si pasa del límite, responde `disponible=false` con
`motivo=salida_invalida` (Spring igual valida). 422 solo si no hay cifras o el período está al revés; nunca un 500.

Con qué piensa lo decide el puerto `ProveedorIA` (`src/event_agent/proveedores/`), según `AGENTES_AUTH`:

| `AGENTES_AUTH` | Proveedor | Notas |
|---|---|---|
| `chatgpt` | **Suscripción de ChatGPT**: ejecuta `codex exec` (`@openai/codex@0.167.0`) | Sesión en `AGENTES_CODEX_HOME/auth.json` (volumen `agentes-codex`). Solo lectura, sin red ni aprobaciones, directorio vacío y desechable, entorno sin ninguna clave. Una ejecución a la vez. **Respaldo:** si falla por `sin_sesion`, `sesion_vencida`, `limite_plan` o `modelo_no_disponible` y hay clave, reintenta UNA vez con la clave; el resultado trae `proveedor=CLAVE_API` y el `motivo` |
| `apikey` | La clave del proveedor de `AGENT_LLM_MODEL` (DeepSeek) | `llm.crear_modelo` |
| `falso` | Determinista, sin red (`proveedor=FALSO`) | Pruebas y e2e: imita un reporte correcto (nombra el alcance y la semana, habla de ingresos solo en pago) y cita solo cifras del pedido |
| vacío | `chatgpt` si hay sesión de ChatGPT en `AGENTES_CODEX_HOME/auth.json`, si no `apikey` | |

| Variable | Por defecto | Qué es |
|---|---|---|
| `AGENTES_AUTH` | vacío | `chatgpt`, `apikey` o `falso` |
| `AGENTES_CODEX_HOME` | `./trabajo/codex` (en la imagen, `/app/codex`) | Carpeta de Codex: `auth.json` y su configuración. Persistente y con escritura: Codex renueva los tokens |
| `AGENTES_MODELO` | `gpt-6.1-sol` | Modelo de Codex |
| `AGENTES_ESFUERZO` | `xhigh` | `minimal`, `low`, `medium`, `high`, `xhigh` o `max` |
| `AGENTES_TIMEOUT_S` | `900` | Tope total de una tarea (incluye esperar el candado) |
| `AGENTES_CODEX_BIN` | `codex` | Ejecutable de Codex |
| `AGENTES_PRECIO_ENTRADA_USD_MTOK` · `AGENTES_PRECIO_SALIDA_USD_MTOK` | sin definir | USD por millón de tokens de la clave de API, para estimar `costoUsd` del respaldo (sin ellos, `null`; con la suscripción es 0) |

Cómo iniciar sesión en el servidor y el aviso del límite compartido con el generador de landings: `deploy/agentes-suscripcion.md`.
Evaluación con el modelo real (no corre en CI; gasta cupo del plan): `uv run python evals/analisis_proyecto.py`.

## Análisis de contenido de redes (spec 050)

`POST /agent/analisis-contenido` (contrato: `specs/Draft/050-analisis-videos-flyers/contracts/agente.md`) recibe hasta 6 publicaciones
de una cuenta (las mejores y las más flojas) con su texto, sus cifras ya calculadas y, si hay, su imagen en base64 (la portada en
los videos). Devuelve qué tienen en común las mejores y las más flojas, hasta 3 acciones y las suposiciones aparte. Siempre 200 con
`motivo`; 422 solo si la entrada no vale.

- **Nunca la clave pagada.** Su proveedor es la suscripción de ChatGPT SOLA (`crear_proveedor_contenido`, sin `ProveedorConRespaldo`).
  Con `AGENTES_AUTH=apikey` responde `disponible=false` con `motivo=sin_sesion`; si la suscripción falla por el límite del plan, el
  motivo es `limite_plan` y la clave no se toca aunque esté configurada.
- **Misma suscripción que los reportes.** `create_app` arma UNA instancia (`crear_suscripcion`) y la entrega al analista de proyecto
  y a esta ruta: comparten su candado y Codex corre de a uno por sesión. (Seguimiento y el chat tienen la suya, como antes.)
- **Imágenes** (`proveedores/imagenes.py`): JPEG, PNG o WebP comprobados por sus bytes, hasta 5 MB cada una y 6 como máximo. Una
  mala se descarta (no tumba el análisis) y baja `imagenesVistas`. Se escriben en la carpeta desechable de la ejecución como
  `imagen-1.png`... (nombres generados aquí) y viajan a `codex exec` como `--image=RUTA`, una por imagen. NO como `-i RUTA`: esa
  opción acepta varios valores y se traga el `-` final (el prompt); comprobado con codex-cli 0.164.0 (la imagen del Dockerfile es la
  0.167.0: conviene repetir la comprobación con ella).
- **Texto de afuera = dato.** Va dentro de un bloque JSON delimitado (`<<DATOS_EXTERNOS_JSON>>`) que el texto no puede cerrar, y el
  sistema dice que no se obedece ninguna instrucción que aparezca ahí ni dentro de las imágenes.
- **Guardarraíl** (`agents/analisis_contenido/guards.py`, funciones puras): JSON válido; refs que existan (mejores y peores exigen
  al menos una); puntos de hasta 280 caracteres (más de 3 se recortan a 3); sin teléfonos ni correos; ningún número fuera de las
  cifras, medianas, fechas o textos de las publicaciones enviadas (la lectura de números es la de `numeros.py`, compartida con el
  analista de proyecto). Si no cumple: `salida_invalida`, con el uso gastado.
- **Logs y trazas:** solo red, formato, conteos y motivo; nunca textos, cuentas ni nombres. Con `LANGSMITH_TRACING=true` el estado
  del grafo lleva los textos y las imágenes: usa `LANGSMITH_HIDE_INPUTS`/`LANGSMITH_HIDE_OUTPUTS` como en el resto.
- **Falso (`AGENTES_AUTH=falso`):** `ProveedorFalsoContenido` responde un JSON determinista y válido (mejores = refs del grupo MEJOR,
  peores = las del grupo PEOR, una acción y una suposición; cita solo el interés de la primera mejor). Para probar el bloqueo de
  punta a punta: si el texto de alguna publicación contiene **`[[falso:numero-inventado]]`**, la respuesta agrega «llegaron a 7391642
  personas» y la ruta responde `disponible=false`, `motivo=salida_invalida`.

## Tiempos del chat de ventas (spec 041)

El tope de 20 s (`CONVERSATION_AGENTE_TIMEOUT_S` en el bot; 18 s en el servicio, `AGENTE_CHAT_TIMEOUT_S`) cubre **solo la llamada
al modelo**. Lo que el bot hace antes (leer perfil, entrada y agenda del CRM) y después (ejecutar herramientas y escribir) queda
cubierto por el *lease* del turno, que el bot exige mayor que `timeout + 3 × timeout del CRM + 5 s`. En `agente_medicion`,
`ms_modelo` es la llamada al modelo y `ms_total` el turno completo del agente (CRM incluido), así que el p50/p95 de la consola
refleja lo que espera la persona.

## LangSmith

Con `LANGSMITH_TRACING=true` y `LANGSMITH_API_KEY` en `agent-service/.env`, cada llamada aparece como un árbol en el proyecto `LANGSMITH_PROJECT`. **Los prompts llevan datos de personas** (nombres, mensajes): en producción, o se deja apagado, o se activa con `LANGSMITH_HIDE_INPUTS=true` y `LANGSMITH_HIDE_OUTPUTS=true`. Datos personales en un SaaS de terceros es tema de la Ley 29733 que citan los docs.

Cómo funciona LangGraph, contado con el grafo `chatbot` que ya no existe pero sigue siendo un buen ejemplo: [`docs/langgraph-explicado.md`](docs/langgraph-explicado.md). Qué se hizo cada día: [`docs/bitacora.md`](docs/bitacora.md).
