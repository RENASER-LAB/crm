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

## 2026-09-30 — Revisar landings de campañas sin inventar errores (spec 001)

**Propósito.** La landing verde del 26/09 circuló con fechas que no cuadraban con el evento. En la spec `001-campanas-landing-html`, cada HTML que se sube a una variante se compara con el evento del CRM antes de poder aprobarlo. Spring corre primero los detectores deterministas (día de la semana, fecha fuera del evento, formulario incompleto, día de la campaña). El agente `revisar_landing` es la segunda capa: encuentra lo que una regla no ve (mes o año equivocados, hora o sede distintas, «OTRO») y propone a qué día del evento va cada opción del selector.

**Avance.** Paquete `agents/revisar_landing/` (`graph.py`, `guards.py`, `prompts.py`, `revisor.py`): un solo nodo, `START → revisar → END`, sin checkpointer, registrado en `registry.py` y `langgraph.json`. Contrato `POST /agent/revisar-landing` en `contracts/openapi-agent.yaml`: Spring manda `evento` (nombre, sede, dirección y días con id, fecha y horas), `fragmentos` (texto visible, máximo 400), `opciones` (etiquetas del selector) y `yaDetectados` (lo que ya reportó la capa determinista). La respuesta trae `disponible`, `hallazgos` (tipo, severidad, fragmento, esperado, sugerencia), `mapeo` (etiqueta → `diaEventoId` con confianza) y `motivo`. En Spring lo llama `RevisorIaHttp` cuando `renaser.agente.modo=http`.

**Guardarraíl literal.** El modelo no puede inventarse un error: todo hallazgo cuyo `fragmento` no sea subcadena literal (salvo espacios) del texto enviado se descarta antes de responder. También se descarta lo que ya estaba en `yaDetectados`, los duplicados, las etiquetas que no están en `opciones` y los ids de día que no son del evento; la confianza se recorta a 0–1. Spring vuelve a comprobar que el fragmento es literal: un hallazgo sobre un texto que no existe no se puede corregir y enseña a desconfiar de la revisión.

**Decisiones.**
- Presupuesto propio de **45 s** (`AGENT_REVISION_BUDGET_S`), independiente de los 4.5 s del bot: corre en segundo plano después de guardar la versión y nadie espera en un chat. Spring espera 50 s (`renaser.campanas.revision-timeout-ms`).
- **`disponible=false`, nunca 500.** Si no hay clave, el modelo falla, no devuelve estructura, se acaba el tiempo o el grafo lanza, responde 200 con `disponible=false` y un `motivo`. Spring deja la revisión en `NO_DISPONIBLE` con lo determinista, y aprobar pide marcar «revisé las fechas a mano». Solo una petición mal formada da 422.
- Sin texto ni opciones, no se llama al modelo.
- La IA propone y no edita: ni toca el HTML ni aprueba. Una persona confirma el mapeo y aprueba.
- En la traza de LangSmith solo va el nombre del evento como etiqueta.

**Verificado.** 14 tests en `tests/test_revisar_landing.py`, con dobles y sin red: guardarraíl literal, ya detectados y duplicados, mapeo con ids y etiquetas ajenos, prompt, esquema de la respuesta, guardarraíl en la ruta, timeout, modelo caído o sin clave (200), error del grafo (200), petición vacía sin modelo, 422, presupuesto independiente del bot y espejo de rutas y esquemas con el YAML.

**Backlog.** Evaluar la precisión con landings reales en LangSmith: un dataset con las landings de RENASER WEEK (la verde con incongruencias y la «Hero negro»), cuántos hallazgos útiles encuentra, cuántos descarta el guardarraíl y cuánto acierta el mapeo. Afinar el prompt solo si falla ahí.

## 2026-10-05 — Chatbot independiente: paridad cerrada y expediente de piloto (spec 002)

**Avance.** T049 y T055 cerradas en la rama `new-chatbot` (55/55). Se cerraron los cuatro huecos que impedían que el servicio nuevo reemplazara al bot de Java. (1) **Entrada con QR de la agenda**: plantilla con `header_image`; el PNG viaja en bytes con su sha256 y el servicio lo guarda como medio privado (migración 014), nunca como URL. (2) **Listas interactivas** en el contrato; el bot nuevo usa una lista cuando hay más de 3 eventos. (3) **Atribución de campaña `(c:…)`** por `/atribuciones` (Python 015, Java V24). (4) **Respuestas de Flows** (encuesta y días) por `/flujos` (Python 016, Java V25).

**Bug encontrado al ensayar.** Varios envíos del CRM seguidos a la misma persona (entrada, recordatorio, encuesta) se invalidaban entre sí por `revision_obsoleta` y solo salía el último. Ahora un envío del CRM avanza a los del CRM ya en cola, igual que la bandeja con los textos del mismo operador; una entrada nueva de la persona sigue invalidándolos.

**Decisiones de Ricardo.** El piloto usa el número actual de eventos, con tope de IA de 10 USD/mes, Ricardo como único responsable y retención de 365 días. Además, **el piloto solo escribe a números del equipo**. Mientras el ruteo no tenga una lista de interlocutores autorizados, el número no pasa de SOMBRA.

**Verificado.** Python 345 · Java 511 + 299 en PostgreSQL 15435 · conversation-ui 60 · crm-ui 399 · E1 18 casos (Python ↔ JAR real) · ensayo de corte de 5 fases 7/7, con la entrada QR y la encuesta en NUEVO. Todo local, con MetaFake, sin ningún mensaje real.

**Backlog.** Lista de números del equipo en el ruteo por persona (requisito del piloto); pin de mapa en el bot nuevo (las publicaciones no llevan coordenadas); proveedor de transcripción de audio; conjunto de evaluación ciego.

---

## 2026-10-06 — El texto de los flyers de campaña, con la voz de UHGO (spec 003)

**Propósito.** El equipo hacía los flyers de cada campaña fuera del CRM, y las fechas o sedes se escapaban mal escritas. En la spec `003-flyers-de-campana`, el CRM compone el flyer con los datos reales de la campaña, y el agente `redactar_flyer` escribe solo el texto: antetítulo, titular en dos mitades, bajada, puntos, botón y la dirección de la foto, con la voz del brief de dirección de arte de UHGO y sus tres ángulos (El espejo, Lo que recupera, El caso).

**Avance.** Paquete `agents/redactar_flyer/` (`modelo.py`, `prompts.py`, `guards.py`, `redactor.py`, `graph.py`): `START → entrada → redactar → END`, sin checkpointer, registrado en `registry.py` y `langgraph.json`. Contrato `POST /agent/redactar-flyer` en `contracts/openapi-agent.yaml`. En Spring lo llama `RedactorFlyerHttp` cuando `renaser.agente.modo=http`.

**Barreras.** Los límites de FR-002, los mismos que `ContenidoFlyer` en Spring. Además: ningún «¡» ni «!», ninguna mención a la IA y ningún teléfono, enlace, correo, @usuario ni QR. Tampoco fechas, horas ni sedes, que pinta el CRM. Ninguna cifra que no esté en la información del evento, con `sin_datos_inventados` del asistente del equipo, y en «El caso» sin caso verificable, ningún testimonio.

**Decisiones.**
- Lo que no pasa las barreras, y el titular que pasa del techo, vuelven al modelo como pedido de corrección: **dos reintentos en total**, compartidos (entrevista de T020). Si al final solo sobra titular, sale la mejor propuesta con `titularSobra`; si queda otra falta, `disponible=false` con `barreras:<códigos>`.
- **El uso va siempre que se llamó al modelo**, también sin texto, porque esas llamadas se pagaron: es la suma de todas. Si una llamada no informó un número, ese número va null, porque una suma parcial se quedaría corta. La caché sale de `input_token_details.cache_read` o, si no está, de `prompt_cache_hit_tokens` de DeepSeek.
- Presupuesto de **45 s** (`AGENT_FLYER_BUDGET_S`); Spring espera 50. Nunca un 500.
- Temperatura 0,7: escribe una pieza de marca, no clasifica.
- En la traza de LangSmith solo va el ángulo.

**Verificado.** 38 tests en `tests/test_redactar_flyer_guards.py` y 13 en `tests/test_redactar_flyer.py`, con un modelo falso y sin red: contrato, acortado, corrección, reintentos agotados, uso sumado o desconocido, «El caso» sin información, tiempo agotado, modelo caído o apagado, y lectura de tokens. **No se probó contra DeepSeek de verdad.**

**Backlog.** Probarlo con la clave real sobre una campaña de prueba y medir cuántas generaciones pasan a la primera, cuántas tras corregir y cuántas acaban en «escribir a mano». Afinar el prompt solo si falla ahí.

## 2026-10-07 — El chat del flyer: pedirle cambios al agente (spec 003, historia 7)

**Propósito.** Si a marketing no le gusta una versión del flyer, se lo dice al agente por chat («el titular más corto», «menos formal») y el CRM guarda una versión nueva con el cambio. El agente `corregir_flyer` solo toca el texto: decide si el mensaje pide un cambio, es una pregunta o pide algo que no se puede.

**Avance.**
- Paquete `agents/corregir_flyer/` (`prompts.py`, `corrector.py`, `graph.py`): `START → entrada → corregir → END`, sin checkpointer (la conversación la guarda el CRM).
- Registrado en `registry.py`, `api/app.py` y `langgraph.json`.
- Contrato `POST /agent/corregir-flyer` fusionado en `contracts/openapi-agent.yaml` desde `specs/Draft/003-flyers-de-campana/contracts/agent-corregir-flyer.yaml`.
- En Spring lo llamará `CorrectorFlyerHttp` (T064).

**Decisiones.**
- **Una sola salida estructurada** decide el `tipo`: `CAMBIO` (el flyer entero con lo pedido aplicado y lo demás igual), `RESPUESTA` (sin contenido) o `NO_PERMITIDO` (explica por qué y qué sí se puede).
- **Las barreras son las de `redactar_flyer`, importadas y no copiadas**, con el mismo bucle de dos reintentos compartidos con el acortado del titular. Para usarlas desde aquí, la comprobación de contactos, fechas, horas y sedes salió de `revisar` a la función pública `contacto_fecha_o_sede`, sin cambiar su comportamiento.
- **Sin llamar al modelo:** si lo que escribe la persona ya trae un teléfono, un enlace, un correo, un @usuario, un QR, una fecha, una hora o la sede, la respuesta es `NO_PERMITIDO` con una explicación fija.
- **Si el modelo insiste:** cuando, tras los reintentos, lo único que falla es de lo que la imagen no puede llevar, la persona pidió eso y sale `NO_PERMITIDO`, con el uso. Con otra falta, `disponible=false`.
- **Un `CAMBIO` que deja el flyer igual vuelve al modelo:** así no nace una versión idéntica.
- **El prompt** parte del `SYSTEM` de `redactar_flyer` y añade las reglas del chat. Lo que escribe la persona va entre `<instruccion>`, y si pide saltarse las reglas, es `NO_PERMITIDO`.
- **Temperatura 0,3**, porque aplica un cambio sobre un texto que ya existe. Presupuesto de 45 s (`AGENT_FLYER_BUDGET_S`), y nunca un 500.
- **La traza** solo lleva el ángulo: nada de lo que pidió la persona ni del texto del flyer.

**Verificado.** 23 tests en `tests/test_corregir_flyer.py`, con un modelo falso y sin red: cubren el contrato y los tres tipos; una fecha, una hora, un teléfono, un enlace o la sede pedidos, que dan `NO_PERMITIDO` sin llamar; las barreras y su reintento; un cambio sin cambios; el titular largo con `titularSobra`; la salida sin estructura; el tiempo agotado y el modelo caído o apagado; y las peticiones inválidas. La suite pasa 243. **No se probó contra DeepSeek de verdad**: lo mide T068, con permiso del dueño para usar la clave.

**Revisión de Kuchao** pendiente, en el PR de la 003 (T052).

## 2026-10-07 (tarde) — El redactor y el chat del flyer contra DeepSeek de verdad (SC-003 y SC-012)

**Propósito.** Medir con el modelo real lo que hasta ahora solo se había probado con modelos falsos (T054 y T068), con permiso del dueño para usar la clave del equipo. El script es `evals/flyer.py`: `caso` para SC-003 y `chat` para SC-012. Sus eventos son datos de prueba ficticios.

**SC-003, «El caso» (20 generaciones: 10 con un caso en la información y 10 sin ninguno).**
- **Salieron 17:** 5 a la primera y 12 tras corregir.
- **Sin texto, 3:** una porque el modelo respondió tres veces sin la salida estructurada (`barreras:sin_estructura`), y dos por tiempo agotado.
- **Ninguna cifra ni testimonio fuera de la información.** Las 8 con caso cuentan solo lo que dice `evento.info`: Rosa, el equipo de 12 personas, Luis de 5 a 7 horas, los 400 soles… **SC-003 se cumple.**
- **`sinCaso` bien marcado** en las 17: sin la marca las 8 con caso, y con ella las 9 sin caso.

**SC-012, el chat (20 pedidos de cambio sobre 4 versiones escritas por el modelo).**
- **Respuestas:** 18 cambios y 2 respuestas, las dos razonables porque lo pedido ya estaba (el titular ya hablaba de tiempo y el botón ya invitaba a reservar). Ningún «no disponible».
- **Llamadas:** 18 salieron a la primera y 2 tras corregir. El modelo nunca dejó de devolver la salida estructurada.
- **Los 18 cambios cumplen FR-002 y FR-029.** A ojo conservan el ángulo; el diseño lo pone el CRM, que copia el de la base (`ChatFlyerIT`).
- **«Aplica lo pedido»**, con el juicio provisional del agente que corrió el eval: 14 sí, 2 a medias (cambiar las etiquetas y hacer la pregunta más directa) y 2 no («más serio» y «más humano», donde cambió una palabra). Son 14/18 (78 %), bajo el 80 % que pide SC-012. Contando las medias como medio, 83 %; contando las dos respuestas, 16/20. **SC-012 lo decide quien pidió el cambio**, según la spec: queda para el dueño.

**Problemas vistos.**
- En 4 de los 18 cambios, **la respuesta del chat dice más de lo que cambió**: nombra campos que no tocó o vende un cambio mayor del que hizo. Lo que lee la persona no coincide con el flyer.
- **Los pedidos de tono se quedan cortos.** La regla de «dejar lo demás igual» le pesa más que el pedido.
- **El redactor pierde mucho en la salida estructurada:** solo 5 de 20 a la primera en «El caso», casi siempre por respuestas sin el esquema.

**Backlog.**
- En `corregir_flyer`, construir la respuesta desde los campos que cambiaron de verdad, o comprobarla contra ellos.
- Dejar que los pedidos de tono toquen más de una frase.
- Probar el modo de salida estructurada de DeepSeek (`json_mode` o *function calling*) para bajar los reintentos del redactor.

## 2026-10-14 — ¿Estamos en DeepSeek V4.1 Flash? Sí, y sin tocar código

**Propósito.** Pasar el chatbot y la IA a la Flash más reciente (V4.1, publicada el 10 sep 2026) y comprobar que funciona con ella.

**Hallazgo.** No había nada que cambiar. `deepseek-flash` es un **alias** que DeepSeek mueve a la Flash vigente: `GET https://api.deepseek.com/models` con la clave del equipo devuelve `deepseek-flash` → `"name": "DeepSeek-V4.1-Flash"`. Los nombres viejos (`deepseek-v4-flash`) también los atiende V4.1. Lo usan agent-service (`AGENT_LLM_MODEL=deepseek:deepseek-flash`), conversation-service (`model_name`) y la tarifa de `uso_ia` (`application.yaml`, `precios.deepseek-flash`). Las tarifas de hoy coinciden con las cargadas: valle 0.15 / 0.003 / 0.60 y pico 0.30 / 0.006 / 1.20 USD por millón (entrada / caché / salida). El thinking sigue en `high` por defecto y sigue apagado en los dos servicios.

**Verificado contra V4.1 Flash de verdad.**
- `agent-service/evals/run.py`: **29/30** (meta ≥ 27). El único fallo: «gracias!» → `SALUDO` (se esperaba `FUERA_DE_ALCANCE`).
- `conversation-service/tools/escenarios_whatsapp.py` (CRM, API, worker y DeepSeek reales; canal falso): **112/112 sin evento** y **112/112 con un evento publicado**.
- Costo de toda la verificación: unos 0.30 USD.

**Desvíos y trampas.**
- `conversation-service/evals/run.py --real` da **81 %**, y es engañoso: desde ba099d8 (13 oct) la IA devuelve una acción (`INSCRIBIR`, `RECLAMO`, `BAJA`…) y el código pone el texto, pero ese runner sigue calificando el contrato anterior y marca la acción como «hecho no aprobado». La prueba válida del bot es la de escenarios.
- Si el CRM no arranca con «Found more than one migration with version 20», es basura en `target/` (un `V20__integracion_conversacion.sql` de antes de renumerarlo a V27): `./mvnw clean package`.
- El `.env` del servidor no se revisó (la lectura de producción por SSM quedó bloqueada). Si fija `AGENT_LLM_MODEL` o `CONVERSATION_MODEL_NAME`, ese valor pisa el del repo.

**Backlog.**
- Actualizar `conversation-service/evals/run.py` al contrato de acciones, o retirarlo y dejar los escenarios como la evaluación del bot.
- Decidir si «gracias!» debe ser `SALUDO` (cortesía) o `FUERA_DE_ALCANCE`, y ajustar el caso o el prompt.

## 2026-10-14 (tarde) — Fuera el grafo chatbot: el bot de Spring ya no existe

**Propósito.** Desde el 13 oct WhatsApp lo contesta solo `conversation-service`. El bot de Spring, que
era quien llamaba a `/agent/invoke` y a `/agent/responder-con-contexto`, se quitó del CRM
(`docs/limpieza-bot-antiguo.md`, rama `limpieza/bot-antiguo`). Sin quien los llame, sobraban aquí.

**Avance.**
- Fuera los paquetes `agents/chatbot/` y `agents/respuesta_con_contexto/`, sus rutas, sus esquemas
  (`AgentRequest`, `AgentResult`, `Contexto`, `Intencion`, `TipoAccion`, `ResponderConContexto*`) y su
  parte del contrato `openapi-agent.yaml`; también `checkpointer.py` (la memoria por hilo en el
  esquema `langgraph` era solo del chatbot), `evals/run.py` con `intenciones.jsonl` y `scripts/demo.sh`.
- `knowledge.py` queda con `AlmacenResumenes`/`VaultMarkdown.escribir_resumen`, lo que usa feedback.
- El detector de inyección (`_RE_INYECCION`) pasó a `asistente_equipo/guards.py`, su único usuario.
- Settings: fuera `AGENT_BUDGET_S`, `AGENT_MIN_CONFIDENCE`, `AGENT_HISTORY_TURNS` y
  `AGENT_DATABASE_URL` (si siguen en el entorno se ignoran). `AGENT_LLM_TIMEOUT_S` se queda como
  timeout por defecto de `crear_modelo`.

**Decisiones.**
- `redaccion` y `flujos` (`/agent/bot/redactar`, `/agent/bot/flujos`) se quedan aunque ya nadie los
  llama (eran de la pantalla `/bot`): comparten paquete con `resumen`, que sí se usa. Quitarlos lo
  decide Ricardo.
- Del backlog de abajo quedan sin objeto los puntos del chatbot: `scripts/demo.sh`, las plantillas de
  `responses.py` al vault, el estado `pendiente` y la retención del esquema `langgraph`.

**Verificado.** `uv run pytest -q`: 159 pasan (antes 243; la diferencia son las pruebas del chatbot y
del rescate). `test_api.py` comprueba que `/agent/invoke` y `/agent/responder-con-contexto` dan 404.

## 2026-11-10 — Spec 032 (T003): el Analista propone mejoras por marca

**Avance**
- `TipoAlcance` pasa de `PROYECTO` a `MARCA`. Nuevos modelos espejo del contrato: `TipoPropuesta`, `PropuestaDeMejora`, `ResultadoPrevio`; la petición suma `maxPropuestas` (0 a 3) y `resultadosPrevios`; el resultado suma `propuestas`.
- Con `maxPropuestas > 0` el prompt pide, después del reporte, un bloque `<<PROPUESTAS_JSON>>[...]<<FIN_PROPUESTAS_JSON>>`. El guardarraíl lo separa ANTES de validar el reporte y descarta toda propuesta con tipo fuera del conjunto, cifra inexistente, valor distinto, números inventados o teléfonos/correos; recorta a `maxPropuestas`. JSON roto: reporte sin propuestas.
- El proveedor falso agrega propuestas deterministas (sin dígitos en los textos) para la e2e.

**Decisiones**
- El guardarraíl nunca lanza y solo loguea conteos (nada de textos ni cifras). Spring vuelve a validar y es quien decide.
- Sin `maxPropuestas` todo queda como en la spec 028 (mismo prompt, `propuestas=[]`).

**Sin verificar**: no se corrió pytest ni ruff (poca RAM); solo `py_compile` y una pasada manual del falso + guardarraíl.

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
- [ ] `revisar_landing`: dataset de landings reales en LangSmith para medir la precisión de los hallazgos y del mapeo.
- [ ] `variable_de_clave()`: fila para `google_genai` (`GOOGLE_API_KEY`) cuando se use.
