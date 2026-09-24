# Bitácora de agent-service (P4)

Una entrada por día de trabajo: qué se hizo, cómo se verificó, qué se decidió y qué queda. Después, el mapa de **cómo crece** esta parte y el **backlog de mejoras**. Se actualiza al cerrar cada sesión; lo que no está aquí, no pasó.

---

## 2026-09-14 — Día 1: del cero al servicio verificado

**Avance**
- Servicio completo: `GET /health`, `POST /agent/invoke`, `POST /agent/feedback/resumen` (contrato `contracts/openapi-agent.yaml`).
- Grafo `chatbot`: `input_guard → clasificar → router → conocimiento | accion | feedback | handoff → output_guard`.
- Grafo `feedback`: `estadisticas → analizar → redactar → escribir` (nota en `vault/resumenes/<slug>/<fecha>.md`).
- Memoria por `thread_id` en Postgres (esquema `langgraph`, usuario `agent_app`) con fallback a RAM.
- 39 tests con dobles (sin red), `evals/` (30 casos + runner local/LangSmith), `langgraph.json` para Studio, `scripts/demo.sh`.
- Docs: `README.md` (operación), `docs/langgraph-explicado.md` (cómo funciona, con historia), esta bitácora.

**Verificado (no en teoría)**
- Los 6 criterios de "Terminado cuando" de `docs/P4`: servicio real sin clave responde `FUERA_DE_ALCANCE` en 44 ms · sede del contexto en "¿dónde es?" · restaurante ⇒ handoff · "ya no voy" propone `CANCELAR_ASISTENCIA` sin ejecutar · dos turnos comparten hilo (6 checkpoints en `langgraph.checkpoints`) · `schemas.py` vs YAML con test.
- `agent_app` recibe `permission denied for schema crm`.
- `langgraph dev` registra `chatbot` y `feedback`.

**Decisiones**
- **DeepSeek** (`deepseek:deepseek-flash`) para el chatbot: clasificar 9 casillas no justifica un modelo caro. Proveedor conmutable por `AGENT_LLM_MODEL`; `langchain-anthropic` instalado por si acaso. Thinking de DeepSeek apagado (viene en `high` por defecto; rompería los 5 s).
- Estructura por agente (`agents/chatbot/`, `agents/feedback/`) en vez del layout plano de `docs/13`: el servicio es un motor de agentes. Mapa en README.
- `ELEGIR_DIAS` va a `nodo_accion` (según `docs/P4` día 2 y el `Accion` del contrato), no a `conocimiento` como dibuja `docs/12` §4.
- Las respuestas de acciones **reconocen, no afirman** ("recibimos tu solicitud de cancelar"): P2 puede rechazar la acción.
- Presupuesto escalonado: modelo 3.5 s < grafo 4.5 s < Spring 5 s. Reintentos del SDK en 0.
- `AGENT_HOST=127.0.0.1` por defecto (red privada, `docs/09`).
- Estado del grafo siempre en JSON plano (`model_dump(mode="json")`): bug encontrado al capturar trazas — LangGraph avisaba de un Enum sin registrar en el checkpoint.
- Solo se toca `agent-service/`. Fuera de ahí solo la sección `# agent-service` de `.env.example` (pendiente de decidir si va en el PR).

**Desvíos respecto a los docs (avisar al equipo)**
- `docs/P4` y `docs/12` dicen `claude-opus-5` + SDK `anthropic`: se usa DeepSeek vía LangChain. Actualizar la línea en `docs/P4` cuando se pueda.
- Layout por paquetes; `src/event_agent/graph.py` no existe en la raíz del paquete.
- Evals y LangSmith existen pero **apagados por defecto** (`docs/12` §7 los deja fuera del 16).

**Pendiente**
- [ ] Clave en `agent-service/.env` → `uv run python evals/run.py` (meta: ≥ 27/30) → `./scripts/demo.sh`.
- [ ] Prueba punta a punta con P1 (día 2).
- [ ] Decidir trazas en demo: apagadas, o `LANGSMITH_HIDE_INPUTS=true`.
- [ ] Pedir a P1 revisar las 9 frases de `responses.py` (él es dueño de todo lo que sale).

Commits: `35b315f` (servicio), `db671a8` (fix JSON), `9a7e371` (merge main). Rama `ricardo`.

---

## 2026-09-23 — El bot contestaba siempre lo mismo y prometía cosas que no pasaban

**Síntoma:** respuestas fijas, "tool calling" que no hacía nada y promesas falsas
("te reenviamos tu código") a personas reales.

**Causas (ninguna era el grafo):**
1. El arreglo del 16/09 (la clave se lee del `.env`) nunca llegó a `main`: con la clave
   solo en el `.env`, el clasificador arrancaba apagado ⇒ todo `FUERA_DE_ALCANCE`.
2. El servicio `agent` solo existía en el compose editado a mano en la EC2. Redesplegar
   desde el repo lo borraba y `RENASER_AGENTE_MODO` volvía a `fake`.
3. Las acciones que propone el agente llegan a `AccionesAgenteNoCableadas` (P2), que las
   **audita y no las ejecuta**. El texto del bot afirmaba el resultado igual.

**Qué se hizo (rama `p4-agente-produccion`):**
- La clave entra por `Settings` y, además, una clave enmascarada (`•`) o con espacios
  apaga el modelo y `/health` dice por qué (`llm.problema_con_la_clave`).
- Las respuestas de acción dicen "Le pasamos al equipo…"; la baja indica la palabra
  `BAJA`, que Spring aplica sola. Test: `tests/test_responses.py`.
- `agent-service/Dockerfile` y el servicio `agent` en `deploy/compose.yaml`. `app` no
  depende de él: si el agente cae, se degrada al texto fijo sin tumbar el despliegue.

**Después, el mismo día:** las acciones ya se ejecutan. `AccionesAgenteComoEventos`
convierte cada propuesta en el evento que produce un botón (`AsistenteConfirmo`,
`AsistenteCancelo`, `AsistenteEligioDias`, `AsistentePidioReenvioQr`) y P2 la valida
con su máquina de estados. La baja no se ejecuta por interpretación del modelo.
Arreglado de paso: una entrada reemitida nunca salía (clave única de la agenda, V6).
`responses.py` acusa recibo sin prometer el resultado, porque P2 puede rechazar.

## 2026-09-23 (tarde) — Gestión de eventos y un bot menos crudo

- **Bug de las 5 horas** (producción): `hibernate.jdbc.time_zone=UTC` corría las horas de
  `dia_evento`. Arreglado con `LocalTimeJdbcType` + V7 (devuelve 5 h a lo guardado por la app).
- **Gestión de eventos** (rama `gestion-eventos`): crear/editar eventos, días, secuencia de
  mensajes, lugar e info para el bot desde `/eventos`, más un tablero (secuencia + kanban de solo
  lectura). `config_en_crm` decide si manda la base o el vault.
- **El agente** recibe dirección, `maps_url`, descripción e `info[]` en el contexto (contrato
  actualizado, opcional) y los prefiere a `vault/faq/`. Respuestas con primer nombre, evento en
  negrita, cómo llegar y qué pasa después. Siguen siendo plantillas: el modelo no redacta.
- Probado en vivo con DeepSeek: confirmar (0.97), ubicación y horario con la info del CRM.

## 2026-09-23 (noche) — Sacar la entrada por WhatsApp

**Avance.** La campaña manda un enlace `wa.me` con el slug entre paréntesis; quien escribe se inscribe en el chat (nombre → «SÍ, ACEPTO» con enlace a `/privacidad`) y recibe su QR al momento. Lo atiende P2 de forma determinista antes que el agente: inscribir no se interpreta. Opcional por evento (`evento.inscripcion_whatsapp`, apagada por defecto; se activa en Compartir). Rama `inscripcion-por-whatsapp`, V10, sin subir.

**Casos.** Ya inscrito → saludo y QR otra vez. Conocido de otro evento → inscrito sin preguntar. «NO» → no se guarda nada. Registro cerrado → lo dice sin pedir datos. El gate solo deja a `INSCRIPCION` contestar texto a un no-asistente, dentro de su ventana; quien se inscribe por chat no recibe la plantilla de confirmación.

**Backlog.** Contestar una vez a desconocidos sin enlace; aviso de «sin responder»; decidir si a los conocidos se les vuelve a pedir el consentimiento. Riesgos y decisiones en el doc del equipo.

## 2026-09-24 — La IA ayuda al equipo, no le escribe a la gente (fase 1 de docs/19)

**Avance.** Paquete `agents/asistente_equipo/` con dos grafos pequeños (`entrada → modelo → salida`), registrados en `registry.py` y `langgraph.json`: `resumen` (`POST /agent/conversacion/resumen`: resumen ≤ 3 oraciones, intención de una lista cerrada, siguiente paso, borrador ≤ 400) y `redaccion` (`POST /agent/bot/redactar`: título, 3–8 disparadores, texto ≤ 1024 y ≤ 3 botones, con los límites de `ReglasDelBot`). Rutas y esquemas nuevos en `contracts/openapi-agent.yaml`; `/agent/invoke` y el chatbot no cambian. Spring: `AgentClient` gana dos métodos por defecto, `/api/conversaciones/{id}/resumen-ia` y `/api/admin/bot/redactar`; la consola, «✨ Resumir» y «✨ Redactar con IA». Nada se envía ni se guarda solo.

**Decisiones.** El guard de salida **recorta y limpia** en vez de fallar, y cambia cada dato que no está en la entrada (precio, fecha, hora, teléfono, enlace, número) por `[COMPLETAR …]`: la regla de `output_guard` sin bloquear. Lo que escribe la persona no se filtra por inyección (es dato, va entre marcas); la descripción del equipo sí. Sin el presupuesto de 5 s: `AGENT_CONSOLA_TIMEOUT_S` 20 / `AGENT_CONSOLA_BUDGET_S` 25 aquí, 30 s en Spring. Errores con código (422 entrada bloqueada, 503 sin modelo) porque quien llama es una persona. Al modelo no va el teléfono; Spring tapa los números largos del chat.

**Backlog.** Evals con ~20 conversaciones reales anonimizadas; que el composer de respuestas acepte el borrador; el 422 de inyección llega a la consola como «IA no disponible».

## 2026-09-24 (noche) — Flujos por evento y una IA que devuelve a la gente a los flujos (fase 2)

**Avance.** Dos grafos nuevos. `flujos` (`POST /agent/bot/flujos`, en `asistente_equipo/`): Spring manda la estructura de los flujos sugeridos (clave, objetivo, pasos) y la IA solo redacta cada paso (≤ 600) y propone frases; lo no respaldado sale `[COMPLETAR …]`, un flujo incompleto se omite (Spring usa su plantilla). `con_contexto` (`POST /agent/responder-con-contexto`, paquete `agents/respuesta_con_contexto/`): responde por WhatsApp **solo** con el contexto del evento y las respuestas configuradas que manda Spring; si el modelo dice que no sabe, baja confianza, pide persona/reclamo, trae un `[COMPLETAR`, o cualquier número/enlace no está en los datos, **handoff**. Recorta a 600, presupuesto de 5 s como `/agent/invoke`, nunca 500. Spring lo llama solo si el evento tiene `respuesta_ia` encendido (V13, apagado por defecto) y el chatbot iba a pasar al equipo.

**Decisiones.** La IA no decide botones ni enlaces entre respuestas: no conoce los ids. Para «¿inventó algo?» se quitan los UUID de los hechos (llenos de dígitos, respaldaban casi cualquier número). Tras dos «no te entendí» seguidos, Spring manda la lista de flujos y **después** el texto de respaldo exacto: un interactivo se guarda con sus opciones pegadas y la consola dejaría de marcar «Pasado al equipo».

**Backlog.** Evals propios de `con_contexto` (preguntas con y sin respuesta en los datos); medir latencia real de las dos llamadas seguidas (invoke + con_contexto) en el peor caso.

---

## Cómo crece esta parte

### Crece sin fricción (está diseñado para eso)

| Agregar… | Qué se toca | Red de seguridad |
|---|---|---|
| Una intención | enum del contrato + `schemas.py` + línea en `prompts.py` + fila en `RUTAS` + plantilla + nota en el vault | sin ruta ⇒ el servicio no arranca; sin enum ⇒ falla el test de espejo |
| Un agente | paquete en `agents/` + `armar_<nombre>` en `registry.py` + línea en `langgraph.json` | no toca a los agentes existentes |
| Otro proveedor de modelo | `AGENT_LLM_MODEL` | correr `evals/run.py` |
| Otra fuente de conocimiento | adaptador que cumpla `Conocimiento` (2 métodos) | los nodos no cambian |
| Una regla en las barreras | función en `guards.py` + test | — |
| Más instancias del servicio | nada (stateless; memoria en Postgres) | el fallback a RAM no se comparte |

### Crece, pero pide diseño

1. **Diálogos con huecos** (varios datos en varios mensajes): hoy cada mensaje es un turno; no hay estado `pendiente`. Añadir clave al estado + nodo que la resuelva.
2. **Datos que Spring no manda**: cambiar el contrato (`contexto`) con P1/P2, o herramientas hacia Spring (después del 16).
3. **Más de una llamada al modelo por mensaje**: come presupuesto. Regla: una llamada; lo demás determinista.
4. **Números fijos en plantillas nuevas**: el `output_guard` los bloquea (`dato_no_respaldado`). El dato debe venir del contexto o del vault.
5. **Memoria sin límite**: `messages` acumula y nadie limpia el esquema `langgraph`. Falta política de retención por evento.
6. **Dos mensajes simultáneos del mismo hilo**: sin bloqueo por `thread_id`. Si aparece, `asyncio.Lock` por hilo en la ruta.
7. **Feedback con cientos de respuestas**: un solo prompt; "menciones" es estimación. Map-reduce cuando haya volumen.
8. **Textos en código**: marketing no los edita; moverlos al vault requiere cambiar `contracts/vault-schema.md` (P2).

### No se puede, y es a propósito

- Que el bot converse libremente o responda temas sin casilla (política de Meta + las tres barreras). Lo nuevo cabe en *clasificar → plantilla* o no va por WhatsApp.
- Modelos sin salida estructurada: el clasificador los descarta; los evals lo delatan.

---

## Backlog de mejoras

**Antes del 16** (baratas, con retorno)
- [ ] Evals con la clave real; afinar prompt solo si baja de ~90 %.
- [ ] Ensayo con `scripts/demo.sh` (servidor + Postgres arriba).
- [ ] Trazas: decidir apagadas o con `LANGSMITH_HIDE_INPUTS`.

**Después del 16** (cada una, un issue)
- [ ] Plantillas de `responses.py` al vault (con P2: esquema).
- [ ] Estado `pendiente` para diálogos con huecos.
- [ ] Retención del esquema `langgraph` (borrar hilos al cerrar el evento).
- [ ] Un modelo por agente en settings → paso previo al supervisor (orquestador fuerte, trabajadores baratos).
- [ ] Feedback map-reduce (clasificar cada respuesta y sumar).
- [ ] Imagen del agente en el flujo `desplegar.yml` (hoy se construye y sube con `desplegar-agente.sh`).
- [ ] `pytest` en CI; validación del frontmatter del vault contra JSON Schema (con P2).
- [ ] Token compartido en la API por si algún día sale de la red privada.
- [ ] `variable_de_clave()`: fila para `google_genai` (`GOOGLE_API_KEY`) cuando se use.
