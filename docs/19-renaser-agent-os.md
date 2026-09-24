# 19 · RENASER Agent OS: hacia dónde crece el CRM con IA sin romper lo que funciona

Estado al 24 sep 2026 (`main` = `4f45d17`, en producción). Propuesta para el equipo, no un
compromiso. Parte de una idea externa (el modelo «AI Sales 2.0» de 30X y las categorías de
GoHighLevel) y la contrasta con lo que **de verdad** hay en el código.

## 1. Resumen en 5 líneas

1. Proponemos ordenar el CRM por las categorías de GoHighLevel (contactos, conversaciones, pipeline, automatización…) y usar el modelo de 30X como checklist de capacidades de venta con IA.
2. Spring sigue siendo el **sistema de registro** y la **única salida a WhatsApp**: todo envío pasa por `PolicyGateImpl`; ningún agente le escribe directo a Meta.
3. El `agent-service` (LangGraph) crece de «clasificador + plantillas» a **supervisor + subgrafos**, primero para ayudar **al equipo** en la consola (redactar, resumir, reportar), no para escribirle a la gente.
4. Lo nuevo entra por contratos que ya existen (`contracts/openapi-agent.yaml`, `AgentActionSink`), migraciones aditivas y flags por evento apagados por defecto.
5. El SDR autónomo y cualquier mensaje proactivo van **al final**, con aprobación humana y opt-in por categoría: el número de WhatsApp es el activo más frágil que tenemos.

## 2. Mapa honesto: GoHighLevel → RENASER

Categorías tomadas de las páginas oficiales de HighLevel (ver §9). Prioridad: 🔴 ahora · 🟠 pronto · 🟡 después · ⚪ no por ahora.

| Categoría GHL | Qué ya existe en RENASER | Qué falta | Prioridad |
|---|---|---|---|
| **Contactos** | Asistentes: tabla `asistente` (V1), `/asistentes` y `/asistentes/:id` (`AsistenteController`, reenviar QR). Interesados: tabla `interesado` (V12) con temperatura FRIO/TIBIO/CALIENTE que solo sube, `/interesados` (`Interesados`, `InteresadosAdminController`). **Fase 2:** `/contactos` (una fila por teléfono) y ficha 360 `/contactos/:id` con eventos, entradas, interés, mensajes, historia, etiquetas y notas (`contacto_etiqueta`, `contacto_nota`, V14; ver §2.1). | Campos personalizados, importar/exportar, fusionar duplicados con otro número. | ✅ base |
| **Conversaciones** | Webhook → inbox → `InboundDespachador`; capa determinista `MenuDelBot` (menú, botones, respuestas configurables de `bot_menu`/`bot_respuesta`, V11, editables en `/bot`); agente LangGraph para lo demás; `/conversaciones` con filtro «Solo las que necesitan respuesta» (*Responder*, *Pasado al equipo*). **Fase 2:** vistas con conteos y filtros por evento, quién escribió último (persona/bot/equipo), ventana, temperatura y etiqueta, todo en la URL (§2.1). | **Responder desde la consola** (hoy `ConversacionesController` es solo lectura, aunque `OrigenEnvio.CONSOLA` ya existe), asignar a una persona, aviso de «sin responder». | 🔴 |
| **Oportunidades / Pipeline** | Solo el **embudo de KPIs** (`KpisService`: conversaciones → interesados → inscritos → confirmados → asistieron) y el kanban de solo lectura de `/eventos/:id/tablero`. **Fase 2:** `/oportunidades` por evento, derivado (Nuevo → Interesado → Inscrito → Confirmado → Asistió, más Perdido); solo «Perdido» se marca a mano (`oportunidad_etapa`, V14). | Valor, dueño y etapas propias: cuando haya algo que se venda (programas pagados). | 🟡 |
| **Calendarios / Eventos** | `evento`, `dia_evento`, `inscripcion_dia` (V1, V8), `/eventos` (crear/editar, días, dirección, «Lo que el bot sabe» en `evento_info`), un día con inscritos no se mueve. | Reprogramar con inscritos y avisar (`cambio_evento` en revisión en Meta). Citas 1:1 no aplican hoy. | 🟡 |
| **Automatización** | Agenda fija por evento (`scheduling/`, `envio_programado`, confirmación, recordatorios, QR, encuesta); bot; inscripción por WhatsApp (`InscripcionPorWhatsApp`, V10, flag `evento.inscripcion_whatsapp`); recordatorio único de inscripción a medias (V12). Motor de flujos personalizables **aparcado** en la rama `flujo-personalizado-wip` (su migración choca con V11 de `main`; tiene que pasar a V13+). | Flujos editables por el equipo; disparadores externos (formularios, pagos). | 🟠 |
| **Marketing** | Plantillas de Meta sincronizadas (`SincronizadorPlantillas`, tabla `plantilla`): 5 aprobadas, 3 en revisión (docs/17). | **No hay campañas** ni difusión masiva. Y está bien así por ahora (ver §6, fase 3). | ⚪ |
| **Sitios / Formularios** | Landing pública `/pase?evento=<slug>` → `IntakeController`; páginas legales `/privacidad`, `/terminos`, `/eliminacion-datos`; entrada `/entrada`; QR también por correo (`correo/`). | Formularios configurables por evento (preguntas extra). | 🟡 |
| **Pagos** | No hay. | Cobro de entradas o programas (enlace de pago, conciliación). Decisión de negocio antes que técnica. | 🟡 |
| **Reputación** | Encuesta post-evento (plantilla `encuesta_post_evento`, `FlowRespondido`, tabla `feedback` V3); grafo `feedback` en el agente que escribe `vault/resumenes/<slug>/<fecha>.md`. | Nada en Spring llama hoy a `/agent/feedback/resumen`; el resumen no se ve en la consola. Reseñas públicas no aplican. | 🟠 |
| **Reportes** | `/kpis` (`/api/admin/kpis`: embudo, bot, salud del canal, serie diaria) y `/metricas` (pantalla para la sala). | Lectura en lenguaje natural («¿qué pasó esta semana?»), comparativo entre eventos. | 🟠 |
| **Consentimiento / cumplimiento** | `consentimiento` con texto y versión (V1), `supresion_global` por teléfono, BAJA determinista (`TextoBaja` → `AsistenteSolicitoBaja`), `PolicyGateImpl` con 6 pasos y rechazo auditado (`MotivoDecision`), tope diario, tope de 30 respuestas/día, ventana de 24 h. | Consentimiento **por categoría** (hoy es uno solo, sin categoría): requisito antes de cualquier mensaje comercial. | 🔴 antes de fase 3 |

### 2.1 Fase 2: contactos, filtros por chat y oportunidades

- **Una persona es un teléfono** (`telefono_normalizado`, E.164), igual que la supresión. Asistente
  e interesado siguen siendo filas por evento; `IndiceContactos` las junta en memoria por teléfono.
- **Clave estable de la ficha:** `/contactos/:id` usa un UUID v3 calculado del teléfono
  (`IndiceContactos.idDe`). No hay que guardarlo en ninguna tabla, no cambia al inscribirse en otro
  evento y no pone el número en la URL, el historial ni los logs de Caddy. La API acepta además el
  id de un asistente, interesado o conversación y responde con el id del contacto (la consola
  corrige la URL), así cualquier lista enlaza con lo que ya tiene.
- **Conversaciones:** `GET /api/conversaciones` suma `eventoId`, `atencion`
  (`RESPONDER`/`PASADO_AL_EQUIPO`/`CUALQUIERA`), `sinLeer`, `ultimo` (`PERSONA`/`BOT`/`EQUIPO`),
  `ventana` (`ABIERTA`/`CERRADA`), `temperatura` y `etiqueta`; `pendientes=true` sigue valiendo. Los
  `conteos` son por faceta (cada chip se cuenta con los demás filtros puestos). «El equipo» es un
  saliente cuyo `whatsapp_outbox.origen` es `CONSOLA` (unido por `provider_message_id`); lo demás
  que salió es «el bot» (incluye la agenda). URL de la consola:
  `/conversaciones?vista=pendientes&evento=<id>&ultimo=PERSONA&etiqueta=vip`.
- **Contactos:** `GET /api/admin/contactos` (`q`, `eventoId`, `etapa`, `etiqueta`, `temperatura`),
  `GET /api/admin/contactos/{clave}`, `GET /api/admin/contactos/etiquetas`,
  `POST|DELETE /api/admin/contactos/{clave}/etiquetas[/{etiqueta}]`,
  `POST|DELETE /api/admin/contactos/{clave}/notas[/{notaId}]`. Etiquetas en minúsculas, ≤ 40,
  letras/números/espacios/guiones; notas ≤ 2000.
- **Oportunidades:** `GET /api/admin/oportunidades?eventoId=`,
  `PUT|DELETE /api/admin/oportunidades/{clave}/eventos/{eventoId}/perdido`. La etapa se deriva
  (`EtapaOportunidad.derivar`): manual → baja/supresión → estado del asistente → temperatura. Quien
  escribió sin elegir evento no aparece en ningún tablero (sí en Contactos, como «Nuevo»).
- Todo lo de `/api/admin/*` va detrás de `RENASER_GESTION_EVENTOS` y del `basic_auth` de Caddy,
  como Interesados. Las listas enmascaran el teléfono; la ficha lo muestra completo.

## 3. 30X → RENASER

El programa de 30X (5 semanas, 10 módulos) usa Obsidian, Clay, n8n, Dapta y ManyChat (según su
página). Aquí se traduce a nuestra pila, no se copia.

| Concepto 30X | Equivalente propuesto en RENASER | Estado hoy |
|---|---|---|
| Segundo cerebro (Obsidian: procedimientos, perfiles, ICP, bitácora de decisiones) | `vault/` en Git ampliado con `procedimientos/`, `icp/`, `decisiones/`, `prompts/`; indexado en pgvector | Existe `vault/` (eventos, faq, resumenes); lo leen Spring y el agente. Sin índice semántico. |
| Contenido / social selling | Fuera de alcance del CRM | No hay |
| Investigación y enriquecimiento de cuentas (Clay) | No aplica tal cual: el público son personas que se inscriben a eventos, no cuentas B2B | No hay |
| Outbound (secuencias email/LinkedIn) y agentes de voz | Fase 3 como mucho, y solo con opt-in | No hay (y a propósito: docs/17, docs/18) |
| Inbound: agente de chat/WhatsApp | Grafo `chatbot` + `MenuDelBot` + inscripción por chat | **Hecho** y en producción |
| Inteligencia conversacional / coaching | Grafo «resumen de conversación» para el equipo | No hay |
| CRM limpio y auto-actualizado | Spring como registro; el agente solo **propone** acciones (`AgentActionSink`) | Hecho para confirmar/cancelar/días/QR; interesados se anotan solos (V12) |
| Scoring | Temperatura de interesados (sube con cada señal) | Hecho, simple y determinista |
| Pipeline y forecasting | Embudo de KPIs; pronóstico de asistencia por evento más adelante | Embudo sí; pronóstico no |
| SDR autónomo | Seguimiento de interesados **redactado por IA y aprobado por una persona** | No hay; es lo último del roadmap |

## 4. Arquitectura objetivo

**Tres sistemas, una sola salida.**

- **Spring Boot = sistema de registro.** Dueño de los datos (`crm`), de la máquina de estados de P2 y de **todo** envío a WhatsApp vía `MensajeriaSaliente` → `PolicyGateImpl` → `CloudApiWhatsAppGateway`. Esto no cambia.
- **LangGraph (`agent-service`) = inteligencia.** Hoy: grafo `chatbot` (`input_guard → clasificar → router → conocimiento | accion | feedback | handoff → output_guard`) y grafo `feedback`. El modelo solo elige 1 de 10 intenciones; el texto sale de `responses.py`. Propuesta: un **supervisor** que enrute a subgrafos por área, implementado con *tool calling* directo (así lo recomienda hoy LangChain; ver §9), sin la librería `langgraph-supervisor`. El `chatbot` actual pasa a ser el subgrafo «atención WhatsApp» **sin cambiar su comportamiento**; los subgrafos nuevos sirven a la consola.
- **n8n = integraciones, pero todavía no.** No está en la pila. Hoy los disparadores (cron, webhooks de Meta) los resuelve Spring (`EnvioWorker`, `shedlock`, `WhatsAppWebhookController`) y funcionan. n8n suma otro servicio que operar, otra base, otras credenciales y otra superficie de ataque (su propia documentación marca el self-hosting como algo que exige conocimiento técnico). Para cuatro personas **no compensa ahora**. Lo reconsideraríamos cuando existan ≥3 integraciones externas reales (pasarela de pago, Google Sheets de un aliado, formularios de terceros) y alguien no-desarrollador tenga que mantenerlas. Si entra, entra **solo** llamando a la API de Spring, nunca a Meta.

```mermaid
flowchart LR
    P[Persona en WhatsApp] -->|webhook| META[Meta Cloud API]
    META --> SP[Spring: inbox + InboundDespachador]
    SP --> MENU[MenuDelBot / BAJA / inscripción: determinista]
    SP -->|/agent/invoke 5 s| SUP[agent-service: supervisor]
    SUP --> CB[subgrafo atención = chatbot actual]
    SUP --> RED[subgrafo redacción/resumen - consola]
    SUP --> REP[subgrafo reportes - consola]
    CB -->|AgentResult: intención + acciones propuestas| SP
    RED -->|borrador| APR[Bandeja de aprobación en la consola]
    APR -->|persona aprueba| SP
    SP --> GATE[PolicyGateImpl: consentimiento, supresión, topes, ventana 24 h, plantilla]
    GATE --> META
    SUP -.lee.-> BRAIN[(vault/ en Git → pgvector)]
    SUP -.checkpointer + store.-> PGL[(Postgres esquema langgraph)]
    SP --> CRM[(Postgres esquema crm)]
    N8N[n8n - más adelante] -.solo API de Spring.-> SP
```

**Memoria.** Hoy existe la de corto plazo: `checkpointer.py` usa `AsyncPostgresSaver` en el esquema `langgraph` con el usuario `agent_app` (que no puede leer `crm`), `thread_id = evento-<id>-asistente-<id>`, con caída a RAM si Postgres no responde. **No** hay memoria de largo plazo (store) ni política de retención (pendiente en la bitácora). Propuesta: `PostgresStore` en el mismo esquema para hechos durables por persona (idioma preferido, «prefiere que le escriban de tarde»), escrito **solo** por el agente y nunca con datos que ya son de Spring.

**Cerebro de la empresa.** Ya tenemos la mitad: `vault/` es Markdown en Git que lee Spring (`VaultEventConfigSource`, frontmatter de `vault/eventos/<slug>.md`, cacheado por fecha de modificación) y el agente (`knowledge.py`: `faq/<slug>/`, escribe `resumenes/`). Ojo: desde V8, con `config_en_crm = true`, **manda la base** y el vault queda para eventos antiguos. Propuesta:

- Los **datos operativos** (fechas, dirección, info del bot) siguen en el CRM. No volver a partir la verdad en dos.
- El vault se vuelve el lugar de **conocimiento del equipo**: procedimientos, perfil del asistente típico, guías de tono, decisiones, resúmenes post-evento. Revisado por PR como hoy.
- Un indexador (job del `agent-service`) trocea esos `.md` y guarda embeddings en **pgvector**, en el esquema `langgraph`. Requiere cambiar la imagen `postgres:16` de `deploy/compose.yaml` por `pgvector/pgvector:pg16` y `CREATE EXTENSION vector`. Es un cambio de infraestructura: probarlo con respaldo (`deploy/respaldo.sh`) antes.
- El retriever solo alimenta a los subgrafos **de consola** al inicio. El subgrafo de atención sigue sin redactar: lo que el `output_guard` no pueda respaldar, no sale.

## 5. Qué NO se rompe y cómo

| Garantía | Cómo se mantiene |
|---|---|
| `contracts/openapi-agent.yaml` | `/agent/invoke` y `AgentResult` no cambian. Lo nuevo va en rutas nuevas (`/agent/consola/...`) con su propio esquema. Test espejo `schemas.py` ↔ YAML ya existe. |
| El agente propone, Spring decide | Toda acción sigue entrando por `AgentActionSink` → `AccionesAgenteComoEventos` → evento de dominio que valida P2. Ningún subgrafo nuevo escribe en `crm` (el usuario `agent_app` ni siquiera puede). |
| `PolicyGateImpl` es la autoridad | Un borrador aprobado sale como `OrigenEnvio.CONSOLA` y pasa los 6 pasos. Si el gate lo frena, se ve en `/conversaciones` con su motivo. |
| Ventana de 24 h | Fuera de ella solo plantillas aprobadas. La IA no puede «saltarse» esto: es el paso 4 del gate. |
| BAJA determinista | Sigue siendo la palabra `BAJA` (`TextoBaja`); el modelo nunca da de baja por interpretación. |
| Flags por evento | Cada capacidad nueva nace apagada por evento, como `inscripcion_whatsapp` (V10). |
| Migraciones aditivas | Solo `ADD COLUMN` con default y tablas nuevas, portables a H2 (sin jsonb, como V1). V13 es de los flujos del bot, V14 de contactos (etiquetas, notas, etapa manual); siguiente libre: V15. La rama `flujo-personalizado-wip` debe renumerarse antes de volver. |
| Despliegue | `desplegar.yml`: pruebas (Angular, Maven, `pytest` del agente) → ECR → SSM con vuelta atrás automática. El agente va después del CRM y con `continue-on-error`: si cae, Spring responde con el texto de respaldo. |
| Presupuesto de latencia | Atención WhatsApp: una llamada al modelo por mensaje, modelo 3.5 s < grafo 4.5 s < Spring 5 s. Los subgrafos de consola no tienen ese límite, pero no comparten ruta con el bot. |

## 6. Roadmap por fases

Esfuerzo: S (≤2 días) · M (≤1 semana) · L (>1 semana). Riesgo WhatsApp: qué tanto puede afectar la calidad del número.

**Fase 0 — hecho**

Bot con clasificación + plantillas, acciones reales vía eventos, menú y respuestas configurables (`/bot`), inscripción por WhatsApp con consentimiento, interesados con temperatura, KPIs, despliegue automático del CRM y del agente, memoria por hilo en Postgres.

**Fase 1 — próximas 2 semanas (solo equipo, nada nuevo sale a la gente sin una persona)**

| Ítem | Esfuerzo | Riesgo WA | Cómo se prueba |
|---|---|---|---|
| Responder desde `/conversaciones` dentro de la ventana (`OrigenEnvio.CONSOLA`, pasa por el gate) | M | Bajo | Test del gate con ventana abierta/cerrada; prueba en local con el harness y un número de prueba. |
| «Resumen y siguiente paso sugerido» en el detalle de conversación (subgrafo `resumen`, solo lectura) | M | Bajo (no envía) | Evals con 20 conversaciones reales anonimizadas; revisión manual del equipo. |
| «Describe la respuesta y la IA la redacta» en `/bot` (borrador que la persona edita y guarda) | S–M | Bajo | El borrador solo llena el formulario; test de que no se guarda solo. Revisar que no invente precios/fechas (reutilizar la regla de `output_guard`). |
| Supervisor mínimo en `agent-service`: enruta `chatbot` (sin cambios) + subgrafos de consola | M | Bajo | Todos los tests actuales del chatbot pasan sin tocar; evals ≥ 27/30 igual que antes. |
| Llamar a `/agent/feedback/resumen` al cerrar el evento y mostrarlo en el tablero | S | Nulo | Test de integración con doble del agente. |
| Retención del esquema `langgraph` (borrar hilos de eventos cerrados) | S | Nulo | Test con hilos viejos; revisar tamaño del esquema antes/después. |

**Fase 2 — 1 a 2 meses**

| Ítem | Esfuerzo | Riesgo WA | Cómo se prueba |
|---|---|---|---|
| Cerebro: ampliar `vault/`, pgvector, indexador y retriever para subgrafos de consola | L | Nulo | Respaldo + migración en copia local; evals de recuperación (preguntas con respuesta conocida). |
| «¿Qué pasó esta semana?» en `/kpis` (subgrafo reportes que lee `KpisResponse`, no la base) | M | Nulo | Comparar cifras del texto contra el JSON de KPIs: cualquier número que no esté ahí se bloquea. |
| Preguntas frecuentes por evento que el bot responda (ampliar `info[]` del contrato más allá de UBICACION/HORARIO) | M | Bajo | Contrato opcional + test espejo; evals nuevos. |
| Consentimiento por categoría (operativo / novedades de eventos) — migración aditiva | M | Bajo | Default «operativo» para todos; el gate exige la categoría del envío. |
| Retomar el motor de flujos (`flujo-personalizado-wip` renumerada) | L | Medio | Flags por evento apagados; prueba e2e local. |
| Store de largo plazo (`PostgresStore`) para preferencias | M | Nulo | Tests con store en memoria; revisar qué se guarda (sin datos sensibles). |

**Fase 3 — después, y solo si fase 1–2 salen bien**

| Ítem | Esfuerzo | Riesgo WA | Cómo se prueba |
|---|---|---|---|
| Bandeja de aprobación de mensajes redactados por IA (interrupt + `Command(resume=…)` de LangGraph, requiere checkpointer, que ya tenemos) | M | Medio | Nada sale sin clic; auditoría de quién aprobó. |
| Seguimiento a interesados (SDR asistido): IA propone mensaje, persona aprueba, solo plantilla aprobada fuera de 24 h, solo con opt-in de la categoría «novedades» | L | **Alto** | Piloto con ≤20 personas que dieron opt-in; vigilar calidad del número y bloqueos cada día; tope estricto. |
| SDR autónomo (sin aprobación) | L | **Alto** | No se plantea hasta tener meses de datos del piloto sin caída de calidad. |
| Pagos, pipeline de ventas | L | Bajo | Cuando exista un producto pagado. |

Por qué lo proactivo va al final: la política de WhatsApp Business exige opt-in antes de contactar, respetar toda solicitud de baja y advierte que los usuarios pueden bloquear o reportar y que Meta puede limitar cuántos mensajes manda una empresa. También exige, al automatizar, una vía clara de escalar a una persona (lo cumplimos con `HABLAR_CON_PERSONA` y el handoff). Hoy el sistema está diseñado para **solo responder** (docs/18, «Por qué no es spam»).

### 6.1 Flujos por evento (fase 2, rama `fase-2-flujos`)

Para que la gente no caiga en el «no te entendí» de siempre, sin plantillas de Meta y sin
escribirle a nadie por iniciativa propia. **Un flujo no es un motor nuevo**: son respuestas de
`bot_respuesta` encadenadas por sus botones («Mostrar otra respuesta») y terminadas en una llamada
clara (✍️ Inscribirme · 🙋 Hablar con alguien · 🏠 Menú). V13 solo añade marcas y dos tablas.

| Pieza | Dónde | Apagado por defecto |
|---|---|---|
| **Entrada de flujo** (`bot_respuesta.inicio`): sale en la tarjeta del evento como lista (hasta 7 entradas + Inscribirme + Hablar con alguien + Menú) | `/bot` → editar respuesta → «Entrada de flujo» | Sí: sin entradas activas, la tarjeta es la de siempre |
| **⭐ Evento destacado**: el próximo evento con entradas activas va primero en el menú | `MenuDelBot` | Sí: solo con entradas activas |
| **Crear flujos sugeridos**: 6 flujos (¿De qué trata? · Precio y pago · Cómo llegar · Horario y qué llevar · Beneficios · Quiero ir) con los datos del evento; textos de la IA (`/agent/bot/flujos`) o plantillas si no contesta | `/bot` → elegir evento → «Flujos del evento» | Nacen **borrador y apagados**; no se activan con `[COMPLETAR …]` |
| **Respuesta con IA** (`evento.respuesta_ia`): si nada coincide y el chatbot iba a pasar al equipo, `/agent/responder-con-contexto` responde solo con los datos del evento y sus respuestas, y ofrece los flujos como botones; si no sabe, el respaldo de siempre | `/bot` → «Flujos del evento» → «Responder con IA cuando nada coincide» (`PUT /api/admin/bot/eventos/{id}/respuesta-ia`) | **Sí** |
| **Rescate tras dos «no te entendí»**: lista de flujos del evento y, al final, el texto de respaldo exacto (la consola sigue marcando «Pasado al equipo») | `RescateDelBot` | Sí: solo con entradas activas |
| **Recorrido** (`bot_recorrido`): quién abre qué flujo y quién toca Inscribirme; bloque «Flujos del bot» en `/kpis` | `RecorridosDelBot`, `KpisService` | — (solo apuntes) |

Todo sale como respuesta, por `PolicyGateImpl`, dentro de la ventana de 24 h.

## 7. UX con IA para el equipo

El usuario final es alguien del equipo sin perfil técnico. Regla: la IA **propone en la pantalla**, la persona decide.

| Función | Dónde vive | Quién la sirve | Nota |
|---|---|---|---|
| «Describe la respuesta y la IA la redacta» | `/bot`, editor de respuesta (`bot_respuesta`) | Subgrafo `redaccion` | Sugiere título, disparadores, texto y hasta 3 botones. Se guarda con el botón de siempre. |
| «Resumen de la conversación y siguiente paso sugerido» | `/conversaciones`, panel de detalle | Subgrafo `resumen` | Ej.: «Pregunta por precio del evento de Arequipa; no inscrito; sugerido: enviarle el enlace de `/pase`». |
| «Respuesta sugerida» al contestar a mano | `/conversaciones` (cuando exista responder) | Subgrafo `redaccion` | Solo dentro de 24 h; el envío pasa por el gate. |
| «¿Qué pasó esta semana?» | `/kpis` (no existe una pantalla «Inicio»; la raíz redirige a `/asistentes`) | Subgrafo `reportes` | Texto corto sobre `KpisResponse`; cada número debe estar en el JSON. |
| Resumen post-evento | `/eventos/:id/tablero` | Grafo `feedback` (ya existe) | Hoy se escribe en el vault y nadie lo ve. |
| Bandeja de aprobación | Pantalla nueva `/aprobaciones` | Supervisor + `interrupt` | Fase 3. |
| «¿A quién contesto primero?» | `/interesados` | Determinista primero (temperatura + último contacto); IA solo para explicar | No hace falta modelo para ordenar. |

## 8. Riesgos y decisiones abiertas

- **Costo de LLM.** Hoy DeepSeek (`deepseek:deepseek-flash`) para una llamada por mensaje: barato. Los subgrafos de consola usan más tokens, pero los invoca una persona. Decisión: modelo por agente en settings (ya en el backlog) y presupuesto mensual con alerta.
- **Datos personales.** Conversaciones y nombres irían a un proveedor externo de LLM y, con LangSmith, a otro más (hoy `LANGSMITH_TRACING=false` por defecto). Decidir: anonimizar teléfonos antes del modelo, `LANGSMITH_HIDE_INPUTS`, y qué entra al store/pgvector (nunca teléfonos). Revisar coherencia con `/privacidad`.
- **Calidad del número de WhatsApp.** Un solo número para todo. Cualquier envío masivo o mal segmentado arriesga bloqueos y límites. Decisión abierta: ¿un segundo número para novedades cuando llegue la fase 3?
- **Dependencia de proveedores.** Meta (canal), DeepSeek (modelo, conmutable por `AGENT_LLM_MODEL`), AWS. LangGraph es librería abierta; la librería `langgraph-supervisor` ya está archivada, por eso no la adoptamos.
- **Equipo pequeño.** Cuatro personas, un dueño del agente. Cada pieza nueva (pgvector, n8n, store) es operación extra. Criterio: no se agrega un servicio si Spring o el `agent-service` pueden hacerlo con poco código.
- **Plantillas en código.** `responses.py` lo edita solo un desarrollador; mover textos al CRM o vault sigue pendiente y choca con la idea de «la IA redacta» del bot en vivo. Decisión: la IA redacta **en la consola**, no en el chat.
- **Docs desactualizadas.** docs/17 dice que a números no inscritos no se responde; desde `MenuDelBot` (V11) reciben el menú. Actualizarla.

## 9. Fuentes (abiertas el 24 sep 2026)

- 30X, AI Sales 2.0: https://30x.com/programas/ai-sales
- `langgraph-supervisor-py` (archivado el 20 sep 2026; el README recomienda el patrón supervisor «directly via tools»): https://github.com/langchain-ai/langgraph-supervisor-py
- LangChain, multi-agente (subagentes como tools, handoffs, router, workflow propio): https://docs.langchain.com/oss/python/langchain/multi-agent
- LangGraph, persistencia (checkpointer y store): https://docs.langchain.com/oss/python/langgraph/persistence
- LangGraph, memoria (`PostgresStore`, `AsyncPostgresSaver`, búsqueda semántica en el store): https://docs.langchain.com/oss/python/langgraph/add-memory
- LangGraph, interrupciones (human-in-the-loop): https://docs.langchain.com/oss/python/langgraph/interrupts
- pgvector (imagen `pgvector/pgvector:pg16`, `CREATE EXTENSION vector`): https://github.com/pgvector/pgvector
- n8n, formas de usarlo (self-hosting vs cloud): https://docs.n8n.io/choose-how-to-use-n8n.md
- HighLevel, CRM: https://www.gohighlevel.com/crm
- HighLevel 101: https://www.gohighlevel.com/post/highlevel-101-everything-you-need-to-know
- HighLevel, pipelines: https://help.gohighlevel.com/support/solutions/articles/155000001982-understanding-pipelines
- Política de WhatsApp Business: https://whatsappbusiness.com/es-la/policy/
