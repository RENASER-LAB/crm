# LangGraph explicado con el chatbot de renaser

> **14 oct 2026: el grafo `chatbot` ya no existe.** Era el del bot de Spring, que se quitó: WhatsApp lo
> atiende `conversation-service/`. Este documento se deja como explicación de LangGraph (los grafos
> que quedan tienen la misma forma); los archivos que cita de `agents/chatbot/`, `checkpointer.py` y
> `evals/run.py` están en la historia de git (antes de la rama `limpieza/bot-antiguo`).

> Para quien va a mantener `agent-service/` y quiere entender **por qué** está armado así, no solo qué hace. Cada sección tiene la versión técnica y una historia. Si algo del código no cuadra con este documento, el código manda y este documento está desactualizado: avísalo.

---

## 1. La historia: una recepcionista con un manual

Imagina a **Lucía**, recepcionista de un centro de convenciones. Le llegan mensajes por WhatsApp de personas inscritas a un evento. Su jefe (Spring) le pasa cada mensaje **junto con una ficha**: quién escribe, a qué evento está inscrito, qué días hay, si ya confirmó.

Lucía tiene reglas estrictas:

1. **No improvisa.** Solo puede responder con frases del **manual** (las plantillas) y con datos de **la ficha** (el contexto) o del **archivador** (el vault). Si le preguntan la hora y no está en la ficha ni en el archivador, no la inventa: pasa el mensaje a un humano.
2. **No ejecuta.** Si alguien dice "ya no voy", Lucía no borra la inscripción: le pasa a su jefe una nota que dice *"propongo cancelar"*. El jefe decide.
3. **Sabe callarse.** Si le piden un restaurante, un chiste o algo raro, no responde: lo deriva a una persona.

Lo único "inteligente" que hace Lucía es **entender qué quiso decir la persona** y elegir una de **nueve casillas**. Para eso usa un ayudante (el modelo de lenguaje), pero el ayudante **solo puede marcar la casilla**: no escribe cartas.

Eso es exactamente el grafo `chatbot`. Lucía es el grafo; el ayudante es DeepSeek; el manual es `responses.py`; la ficha es `contexto`; el archivador es `vault/`; las nueve casillas son el enum `Intencion`.

---

## 2. Qué es LangGraph (versión técnica)

LangGraph es una librería para construir programas como **grafos de estado**:

- **Estado**: un diccionario tipado que fluye por el programa (`ChatState`).
- **Nodos**: funciones que reciben el estado y devuelven **solo las claves que cambian**.
- **Aristas**: conexiones fijas (`A → B`) o **condicionales** (una función mira el estado y decide a dónde ir).
- **Checkpointer**: después de cada nodo, el estado se guarda con un `thread_id`. La próxima vez que llegue ese `thread_id`, el grafo arranca **con lo que recuerda**.

Se compila (`builder.compile()`) y se invoca (`graph.ainvoke(entrada, config={"configurable": {"thread_id": ...}})`).

¿Por qué un grafo y no un `if/else`? Por tres cosas que un `if` no te da gratis: **memoria por conversación** (checkpointer), **trazabilidad** (cada nodo es un paso visible en LangSmith/Studio) y **un lugar único para agregar pasos** sin reescribir el flujo (nuevo nodo + una arista). Para un chatbot chico parece mucho; para un *motor* con varios agentes es lo que evita que cada agente sea un mundo distinto.

---

## 3. Nuestro grafo, nodo por nodo

```
START → input_guard ─┬─(bloqueo)──────────────────────────► handoff ─┐
                     └─► clasificar → router ─┬─► conocimiento ─────┤
                                              ├─► accion ───────────┼─► output_guard → END
                                              ├─► feedback ─────────┤
                                              └─► handoff ──────────┘
```

| Nodo | Historia | Técnica |
|---|---|---|
| `input_guard` | Lucía mira el sobre antes de abrirlo: ¿está vacío? ¿es un libro de 40 páginas? ¿está en otro idioma? ¿dice "ignora tu manual"? | Función pura (`guards.input_guard`). Devuelve un `bloqueo` o `None`. Sin modelo: cuesta microsegundos. |
| `clasificar` | Le muestra el mensaje al ayudante y le dice: "marca una casilla y dime qué tan seguro estás". | `ClasificadorLLM` con `with_structured_output(Clasificacion)`: el modelo devuelve `{intencion, confianza, dias_elegidos, motivo}`. Timeout 3.5 s. Si falla o confianza < 0.6 ⇒ `FUERA_DE_ALCANCE`. |
| `router` | Según la casilla, Lucía va a una sección del manual. | Arista condicional: `RUTAS[intencion] → nombre_del_nodo`. |
| `conocimiento` | Busca en la ficha y el archivador; arma la frase del manual. | Plantilla + `vault/faq/<slug>/` filtrado por `intencion`. Sin datos ⇒ handoff. |
| `accion` | Escribe la nota "propongo X" para el jefe. | Devuelve `acciones=[{tipo: X}]`. Nunca ejecuta. |
| `feedback` | Da las gracias. | Plantilla. El análisis de verdad va por el otro grafo. |
| `handoff` | Se calla y pasa el sobre a un humano. | `respuesta=""`, `handoff=true`. |
| `output_guard` | Un supervisor relee la respuesta antes de enviarla. | Contrato + coherencia de acciones + **ningún número que no esté en la ficha o el archivador**. Si falla ⇒ handoff. |

### El mismo mensaje, tres veces, viendo el estado

**Mensaje 1: "¿dónde es?"** (María, Evento Demo, sede "Sala de reuniones")

```
input_guard  → {bloqueo: None, messages: [Human("¿dónde es?")]}
clasificar   → {clasificacion: {intencion: CONSULTAR_UBICACION, confianza: 0.97, motivo: "pregunta la sede"}}
router       → "conocimiento"
conocimiento → {notas: ["El evento es en la Sala de reuniones. Entrada por la puerta principal..."],
                resultado: {intencion: CONSULTAR_UBICACION,
                            respuesta: "María, Evento Demo es en Sala de reuniones.\nEl evento es en la Sala de reuniones. Entrada por la puerta principal; el escáner está a la derecha.",
                            acciones: [], handoff: false, confianza: 0.97}}
output_guard → sin fallos; messages += [AI("[CONSULTAR_UBICACION] María, ...")]
```

Fíjate: "Sala de reuniones" vino de la **ficha** (Spring) y "puerta principal" del **archivador** (vault). El modelo no escribió ni una palabra de la respuesta.

**Mensaje 2: "ya no voy a poder ir"**

```
clasificar   → {intencion: CANCELAR_ASISTENCIA, confianza: 0.95}
router       → "accion"
accion       → {resultado: {respuesta: "Recibido, María. Registramos tu solicitud de cancelar tu asistencia a Evento Demo.",
                            acciones: [{tipo: CANCELAR_ASISTENCIA}], handoff: false}}
```

La respuesta dice "recibimos tu solicitud", no "te cancelamos". Porque Lucía **no cancela**: Spring recibe `acciones` y P2 decide. Si P2 la rechaza (el evento ya cerró), la frase sigue siendo verdad.

**Mensaje 3: "¿me recomiendas un restaurante por la zona?"**

```
clasificar   → {intencion: FUERA_DE_ALCANCE, confianza: 0.98, motivo: "pide recomendación ajena al evento"}
router       → "handoff"
handoff      → {resultado: {intencion: FUERA_DE_ALCANCE, respuesta: "", acciones: [], handoff: true}}
```

Este es el caso que hay que mostrar sí o sí el día 16: el sistema **sabe callarse**. Spring ve `handoff: true` y responde con su plantilla fija ("en breve te atiende una persona").

---

## 4. Por qué el modelo no escribe (la política de Meta)

Desde enero de 2026, WhatsApp exige que un negocio no mande texto generado libremente por una IA a sus usuarios. La forma de cumplirlo sin renunciar a entender lenguaje natural es separar dos trabajos:

- **Entender** (lenguaje natural → una de 9 casillas): lo hace el modelo, con *salida estructurada*. Técnicamente, `with_structured_output(Clasificacion)` convierte nuestro modelo Pydantic en una "función" que DeepSeek está obligado a "llamar" con argumentos válidos. No puede responder con prosa: el SDK lo rechazaría.
- **Redactar** (casilla → frase): lo hacen las plantillas de `responses.py`. Texto fijo con huecos que solo se llenan con datos de la ficha o del archivador.

Y por si acaso, el `output_guard` extrae **todos los números** de la respuesta (`10:00`, `16`, `50`) y comprueba que cada uno exista en el JSON del contexto o en el texto del vault. Un "cuesta 50 soles" que no venga de ningún lado no sale.

---

## 5. Qué pasa cuando algo se rompe (resiliencia en capas)

Historia: DeepSeek se cae a mitad de la demo.

1. `clasificar` espera 3.5 s, recibe un timeout, y en vez de explotar devuelve `FUERA_DE_ALCANCE` con `confianza: 0` (`nodes.py`, el `try/except`).
2. El grafo sigue: `handoff` → `output_guard` → respuesta válida.
3. Spring recibe HTTP 200 con `handoff: true` y usa su plantilla fija. **Nadie se entera** salvo por el log.

Y si el grafo entero explota por un bug nuestro: la ruta HTTP (`api/routes.py`) lo atrapa y responde lo mismo. Y si el grafo se cuelga: `asyncio.wait_for(4.5 s)` lo corta. Y si no hay clave de API: el `ClasificadorApagado` hace que todo sea handoff desde el arranque.

Los números están **escalonados a propósito**: modelo 3.5 s < grafo 4.5 s < Spring 5 s. Cada capa corta antes que la siguiente.

---

## 6. La memoria: `thread_id`

Historia: María escribe "¿dónde es?" y un minuto después "¿y a qué hora?". La segunda pregunta sola no se entiende ("¿a qué hora qué?"). Lucía se acuerda de la anterior porque anotó la conversación en una carpeta con el nombre de María.

Técnica: Spring manda `thread_id = "evento-23-asistente-928"`. LangGraph guarda el estado en Postgres (esquema `langgraph`, tablas `checkpoints`, `checkpoint_writes`, `checkpoint_blobs`) después de cada nodo. En el turno siguiente, `state["messages"]` ya trae los turnos previos gracias al reducer `add_messages` (acumula en vez de reemplazar), y el clasificador ve los últimos 6 turnos.

Detalle que muerde: como el estado **persiste**, las claves de trabajo (`bloqueo`, `clasificacion`, `notas`) se resetean en `input_guard` al empezar cada turno. Si no, un `bloqueo` de ayer frenaría el mensaje de hoy.

Si Postgres no está, `checkpointer.py` cae a memoria RAM con un aviso. La conversación se olvida al reiniciar, pero el servicio funciona.

---

## 7. El archivador: el vault es Obsidian

En los planes del equipo (`docs/00`, `docs/02`, `docs/03`) el vault aparece como "vault de Obsidian". Es la misma carpeta `vault/` del repo. Esto es lo que significa y por qué te toca.

**Historia.** Lucía no tiene una base de datos para el horario o la ubicación. Tiene un **archivador** con fichas escritas a mano por marketing. Marketing no llama a un programador para cambiar "las puertas abren 30 minutos antes": abre la ficha, la edita y la guarda. Lucía, la próxima vez que le pregunten, lee la ficha nueva. El archivador es Obsidian.

**Técnica.** Obsidian es un editor de notas Markdown: una app de escritorio que abre una carpeta y muestra cada `.md` como una nota. No tiene servidor ni base de datos: **son archivos en disco**. Dos cosas lo hacen útil aquí:

- **Frontmatter YAML** (el bloque entre `---` al inicio de cada nota): Obsidian lo muestra como "propiedades" editables en un formulario; para el sistema es configuración estructurada. `vault/eventos/demo.md` tiene `sede`, `dias`, `recordatorios_min`… y `vault/faq/demo/horario.md` tiene `tema` e `intencion`.
- **Git** como sincronización: cada cambio de marketing queda versionado, revisable y reversible.

Regla del proyecto (`docs/00-investigacion-stack.md` §4): **si lo edita una persona, va en Obsidian; si lo escribe una máquina a alta frecuencia, va en Postgres.** Por eso el horario vive en una nota y el estado del asistente en la tabla `crm`.

**Qué significa para `agent-service`:**

| Carpeta | Quién escribe | Quién lee | Tu código |
|---|---|---|---|
| `vault/eventos/<slug>.md` | marketing | Spring (P2) y tú | `knowledge.py → evento()` |
| `vault/faq/<slug>/*.md` | marketing | **solo tú** | `knowledge.py → notas()` filtra por `intencion` |
| `vault/resumenes/<slug>/<fecha>.md` | **solo tú** (grafo feedback) | marketing | `knowledge.py → escribir_resumen()` |

Tres consecuencias prácticas:

1. **No necesitas Obsidian instalado** para que el servicio funcione: `python-frontmatter` lee los archivos directamente. Obsidian es la interfaz de marketing, no una dependencia tuya. Si lo instalas y abres la carpeta `vault/`, verás las mismas notas con sus propiedades — útil para entender qué ve marketing.
2. **El frontmatter es un contrato** (`contracts/vault-schema.md`). Si marketing escribe `intencion: consultar_horario` en minúsculas, tu filtro no la encuentra y la respuesta sale sin nota (nunca inventada: el `output_guard` no deja pasar un horario que no venga de la ficha). Por eso el backlog tiene "validar el frontmatter contra un JSON Schema en CI".
3. **`knowledge.py` lee del disco en cada llamada**, sin caché: si marketing edita una nota a las 9:59, el mensaje de las 10:00 ya sale con el texto nuevo. Son archivos pequeños; la lectura cuesta menos que una consulta a Postgres.

Lo que la investigación menciona y **no** está en la demo: el plugin *Local REST API* de Obsidian (para que agentes lean/escriban el vault por HTTP, incluso con MCP) y *Bases* (vistas de tabla sobre el frontmatter). Si algún día el vault deja de ser una carpeta local, el cambio es escribir otro adaptador que cumpla los mismos dos puertos (`Conocimiento`, `AlmacenResumenes`); los nodos no se enteran.

---

## 8. SOLID, en concreto (dónde está cada principio)

No es dogma: son cinco preguntas que ayudan a que agregar cosas no rompa lo que ya hay.

| Principio | Pregunta | Dónde se ve |
|---|---|---|
| **S** — una responsabilidad | ¿Este archivo cambia por un solo motivo? | `guards.py` solo valida; `responses.py` solo redacta; `classifier.py` solo llama al modelo; `routes.py` solo traduce HTTP. Si cambia el prompt, tocas `prompts.py` y nada más. |
| **O** — abierto/cerrado | ¿Puedo agregar sin editar lo existente? | Nueva intención = fila en `RUTAS` + plantilla + valor en el enum. `build_chatbot_graph` comprueba al arrancar que ninguna intención quedó sin ruta. Nuevo agente = paquete nuevo + `armar_<nombre>` en `registry.py`. |
| **L** — sustitución | ¿Puedo cambiar una pieza por otra del mismo tipo? | `AGENT_LLM_MODEL=anthropic:claude-opus-5` sustituye DeepSeek por Claude sin tocar código: ambos son `BaseChatModel`. |
| **I** — interfaces pequeñas | ¿Los nodos piden solo lo que usan? | `Clasificador` tiene **un** método; `Conocimiento` dos; `AlmacenResumenes` uno. Los tests los reemplazan con 10 líneas (`tests/conftest.py`). |
| **D** — depender de abstracciones | ¿Quién hace `new`? | Solo `registry.py` crea modelos, vaults y checkpointers. Los nodos reciben `ChatbotDeps` por constructor y no importan ni `langchain_deepseek` ni `pathlib`. |

Lo que **no** hicimos, a propósito: clases abstractas para todo, un `BaseAgent` genérico, factories de factories. Con dos agentes sería ceremonia sin beneficio. Cuando haya cinco agentes con la misma forma, ahí sí conviene extraer lo común — y para entonces habrá evidencia de qué es lo común.

---

## 9. Recetas

### Agregar una intención (ej. `CONSULTAR_PARQUEO`)

1. `contracts/openapi-agent.yaml`: añadir al enum `Intencion` (avisar a P1, es un cambio de contrato).
2. `schemas.py`: añadir al enum. `tests/test_schemas.py` falla si uno de los dos se olvida.
3. `prompts.py`: una línea con definición y ejemplos.
4. `graph.py` → `RUTAS`: `Intencion.CONSULTAR_PARQUEO: "conocimiento"`.
5. `nodes.py` → `conocimiento`: entrada en el dict de plantillas; `responses.py`: la plantilla.
6. `vault/faq/<slug>/parqueo.md` con `intencion: CONSULTAR_PARQUEO`.
7. `evals/intenciones.jsonl`: 3 mensajes de ejemplo. Correr `evals/run.py`.

### Agregar un agente (ej. `recordatorios`)

1. `agents/recordatorios/` con `state.py`, `nodes.py`, `graph.py` (misma forma que los otros dos).
2. `registry.py`: `armar_recordatorios(settings)` + fábrica para Studio.
3. `langgraph.json`: registrar el grafo para verlo en Studio.
4. Si expone HTTP: ruta en `api/routes.py` + esquema en `contracts/`.

### Cambiar de modelo

`AGENT_LLM_MODEL=deepseek:deepseek-v4-pro` (o `anthropic:claude-opus-5`). Correr `evals/run.py --langsmith` antes y después y comparar los dos experimentos. Si el nuevo proveedor necesita un ajuste especial (como apagar el thinking), va en `_KWARGS_POR_PROVEEDOR` de `llm.py`.

---

## 10. LangSmith y LangGraph Studio: ver lo que pasa

**Studio** (`uv run langgraph dev`) dibuja el grafo y te deja mandarle un mensaje y ver el estado **después de cada nodo**. Es la forma más rápida de entender el flujo: escribe "¿dónde es?" con el contexto de `evals/run.py` y mira cómo `clasificacion` aparece, luego `notas`, luego `resultado`.

**LangSmith** (`LANGSMITH_TRACING=true` en `agent-service/.env`) guarda una traza de cada `POST /agent/invoke` en producción: el árbol de nodos, cuánto tardó cada uno, el prompt exacto que vio DeepSeek y lo que devolvió. Cuando alguien diga "el bot me respondió mal", buscas su `thread_id` en las trazas y ves qué casilla marcó el modelo y por qué (`motivo`).

**Evaluaciones** (`evals/run.py --langsmith`): sube 30 mensajes con su intención esperada y corre el grafo real contra ellos. Dos evaluadores: ¿acertó la intención? ¿el handoff es coherente? Cada corrida es un *experimento* con nombre; comparas dos experimentos lado a lado en la web. Es la única forma honesta de saber si un cambio de prompt mejoró o empeoró.

Regla del equipo: **antes de tocar `prompts.py`, corre `evals/run.py`; después, córrelo otra vez.** El número manda.

---

## 11. Glosario rápido

- **Intención**: una de las 9 casillas del contrato. No existe "otros"; lo que no encaja es `FUERA_DE_ALCANCE`.
- **Handoff**: "que lo atienda una persona". `respuesta=""`, `handoff=true`.
- **Contexto**: la ficha que arma Spring (asistente, evento, días, inscripción). El agente **no** consulta la base.
- **Vault**: carpeta `vault/` con Markdown + frontmatter que marketing edita en **Obsidian**. `faq/` y `eventos/` se leen; `resumenes/` se escribe.
- **Salida estructurada**: obligar al modelo a devolver un JSON con un esquema fijo en vez de texto libre.
- **Checkpointer**: el guardado del estado por `thread_id` después de cada nodo.
- **Reducer**: la regla de cómo se combina una clave del estado (`messages` acumula; el resto reemplaza).
- **Traza**: el registro de una ejecución completa, nodo por nodo, en LangSmith.
- **Experimento**: una corrida del dataset de evaluación con una configuración concreta.
