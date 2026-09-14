# Plan de integración — CRM de eventos (Spring + LangGraph + WhatsApp)

## Contexto

Cuatro personas, dos días, dos procesos (Java + Python), una UI. El riesgo principal identificado no es que una pieza falle sino que **el 15 a las 18:00 todo funcione por separado y nada hable con nada**. Este plan elimina ese riesgo fijando desde la hora 0: la estructura de carpetas con dueño único, los contratos entre módulos (entradas/salidas exactas), las versiones falsas de cada frontera, y cuatro puntos de integración obligatorios. Después de aprobado, se escribe al repo como `docs/13-plan-integracion.md` + carpeta `contracts/` + esqueleto de carpetas con README por dueño + `docker-compose.yml`.

Supuestos (no bloquean, se ajustan si cambian):
- La landing existente puede hacer `POST` a nuestra API. Si no, se agrega un lector de Google Sheets bajo `intake/` (P2, día 2).
- El cliente agregará la casilla de consentimiento a la landing si no la tiene. Dependencia externa; se pide hoy.

---

## 1. Estructura del monorepo y dueños

```
renaser-crm/
├── docker-compose.yml                 postgres (esquemas crm + langgraph)      HORA 0 · todos
├── .env.example                                                                HORA 0 · todos
├── contracts/                         ★ FUENTE DE VERDAD DE LA UNIÓN           dueño P2, cambio = PR aprobado por ambos lados
│   ├── openapi-crm.yaml               REST del CRM (UI, landing, escáner)
│   ├── openapi-agent.yaml             Spring → Agent Service
│   ├── events.md                      eventos de dominio internos (Spring)
│   ├── templates.md                   plantillas WhatsApp: nombres + variables
│   ├── ticket-format.md               formato del token QR
│   └── vault-schema.md                frontmatter de las notas
│
├── src/ (raíz del repo)               Spring Boot 4.1 · Java 25 · Maven · Modulith
│   ├── pom.xml                                                            HORA 0 · todos (después, avisando)
│   └── main/java/com/renaser/crm/renaser_crm/
│       ├── shared/                    puertos, eventos, DTOs                   P2 (cambios: avisar al consumidor)
│       │   ├── ports/                 WhatsAppGateway, ChannelPolicy, PolicyGate, TicketSigner, EventConfigSource, AgentClient
│       │   ├── events/                records de eventos de dominio
│       │   └── dto/
│       ├── intake/                    entrada desde la landing                 P2
│       ├── attendee/                  asistente, evento, día, estados          P2
│       ├── consent/                   consentimiento, supresión                P2
│       ├── policy/                    filtro único de salida                   P2
│       ├── ticketing/                 QR por día, firma Ed25519                P2
│       ├── api/                       controllers REST del CRM                 P2
│       ├── whatsapp/                  webhook, inbox, gateway, outbox          P1
│       ├── scheduling/                envio_programado + worker                P1
│       └── agentclient/               cliente HTTP al agente + fallback        P1
│   └── src/main/resources/
│       ├── application.yml            HORA 0
│       ├── application-dev.yml        activa todos los fakes                   HORA 0
│       └── db/migration/
│           ├── V1__schema.sql         HORA 0 · todos. Nunca se edita después
│           ├── V2__p1_*.sql           P1 numera las suyas
│           └── V3__p2_*.sql           P2 numera las suyas
│
├── agent-service/                     Python 3.12 · FastAPI · LangGraph        P4 (única carpeta que toca)
│   ├── pyproject.toml
│   ├── app.py                         POST /agent/invoke · POST /agent/feedback/resumen · GET /health
│   └── src/event_agent/
│       ├── schemas.py                 Pydantic = espejo exacto de openapi-agent.yaml
│       ├── state.py
│       ├── graph.py
│       ├── nodes.py
│       ├── guards.py
│       ├── knowledge.py               lee vault/faq y vault/eventos (solo lectura)
│       └── feedback.py                grafo de resumen → escribe vault/resumenes
│
├── crm-ui/                            Angular                                   P3
│   └── src/app/
│       ├── core/api/                  cliente generado desde contracts/openapi-crm.yaml (no se escribe a mano)
│       ├── features/attendees/        lista, detalle, reenviar QR, check-in manual
│       ├── features/checkin/          escáner: cámara, verificación Ed25519 local, cola offline
│       ├── features/metrics/          panel
│       └── shared/
│
└── vault/                             Markdown · Git                            estructura: P2 · contenido: marketing
    ├── eventos/<slug>.md              config del evento (lee Spring)
    ├── faq/<slug>/*.md                conocimiento curado (lee el agente)
    └── resumenes/<slug>/*.md          salida del agente (escribe el agente)
```

**Reglas de propiedad**
1. Nadie edita una carpeta ajena. Lo que necesites de otro, se agrega al puerto o al contrato y se avisa.
2. `contracts/` es de P2 pero **ningún cambio se mergea sin aprobación del consumidor** de ese contrato.
3. `V1__schema.sql`, `pom.xml`, `application*.yml`: se escriben en la hora 0 y después solo avisando en el grupo.
4. `crm-ui/core/api/` se **genera** desde el OpenAPI; si P3 necesita un campo, lo pide en `contracts/`.

---

## 2. Contratos — entradas y salidas de cada módulo

### 2.1 REST del CRM (`contracts/openapi-crm.yaml`) — provee P2, consumen P3 + landing

| Endpoint | Entrada | Salida |
|---|---|---|
| `POST /api/intake` | `{eventoSlug, nombre, telefono(E.164), email?, dias?[fecha], consentimiento{aceptado, textoVersion, textoAceptado, ip, canalOrigen: LANDING\|CTWA\|IMPORTACION}, origen?{utm_source, ctwa_clid}}` | `201 {asistenteId, estado, diasInscritos[]}` · `200` si ya existía (idempotente por telefono+evento) · `400` validación · `422 {code: SIN_CONSENTIMIENTO \| SUPRIMIDO \| REGISTRO_CERRADO}` |
| `GET /api/asistentes?eventoId&q&estado&page&size` | query | `{items[{id, nombre, telefonoEnmascarado, estado, dias[], ultimoContacto}], total}` |
| `GET /api/asistentes/{id}` | — | detalle + historial de envíos + escaneos |
| `POST /api/asistentes/{id}/reenviar-qr` | `{diaEventoId}` | `202` (invalida el anterior, emite nuevo, encola envío) |
| `POST /api/checkin/scan` | `{token, dispositivoId, escaneadoEn}` | **siempre `200`** `{resultado: VALIDO\|YA_ESCANEADO\|VENCIDO\|INVALIDO, nombre?, diaEventoId?, primerEscaneo?}` |
| `POST /api/checkin/scan/lote` | `[{token, dispositivoId, escaneadoEn}]` | `[{token, resultado, ...}]` (sincronización de la cola offline) |
| `POST /api/checkin/manual` | `{asistenteId, diaEventoId, motivo, staffUsuario}` | `200 {resultado}` |
| `GET /api/checkin/clave-publica` | — | `{alg: "Ed25519", publicKey: base64}` |
| `GET /api/eventos/{id}/metricas` | — | `{registrados, confirmados, escaneados, noShow, respondieron, porDia[]}` |
| `GET /api/eventos` | — | lista |

Webhook (P1, fuera del OpenAPI de la UI): `GET /webhooks/whatsapp` (hub.challenge) · `POST /webhooks/whatsapp` (firma `X-Hub-Signature-256`, guarda en inbox, `200` inmediato).

### 2.2 Agent Service (`contracts/openapi-agent.yaml`) — provee P4, consume P1

**`POST /agent/invoke`**
```json
// entrada (Spring precarga todo; el agente NO consulta la base)
{ "thread_id": "evento-<id>-asistente-<id>",
  "mensaje": "¿a qué hora empieza?",
  "contexto": {
    "asistente":   { "id": "…", "nombre": "María" },
    "evento":      { "id": "…", "slug": "…", "nombre": "…", "sede": "…" },
    "dias":        [ { "id": "…", "fecha": "2026-10-20", "inicio": "09:00", "fin": "18:00" } ],
    "inscripcion": { "estado": "CONFIRMADO", "dias": ["…"] } } }
// salida
{ "intencion": "CONSULTAR_HORARIO",
  "respuesta": "María, el congreso empieza el lunes 20 a las 9:00.",
  "acciones": [ { "tipo": "CONFIRMAR_ASISTENCIA|CANCELAR_ASISTENCIA|REENVIAR_QR|SOLICITAR_BAJA|ELEGIR_DIAS", "diaEventoId": "…?" } ],
  "handoff": false,
  "confianza": 0.94 }
```
Intenciones (lista cerrada, sin "otros"): `CONFIRMAR_ASISTENCIA · CANCELAR_ASISTENCIA · ELEGIR_DIAS · CONSULTAR_UBICACION · CONSULTAR_HORARIO · REENVIAR_QR · DAR_FEEDBACK · SOLICITAR_BAJA · FUERA_DE_ALCANCE`.

**`POST /agent/feedback/resumen`**: `{evento_slug, respuestas[{asistente_id, calificacion, bien, mejorar}]}` → `{resumen_md, temas[{nombre, menciones, sentimiento}], escrito_en: "vault/resumenes/<slug>/<fecha>.md"}`.

**`GET /health`** → `200`. Timeout del lado Spring: **5 s**; si falla → fallback.

### 2.3 Eventos de dominio (`contracts/events.md`) — Spring `ApplicationEvent`, records en `shared/events/`

| Evento | Publica | Escucha | Payload |
|---|---|---|---|
| `MensajeEntranteRecibido` | P1 | P1 (`agentclient`) | `conversacionId, telefono, asistenteId?, tipo(TEXTO\|BOTON\|FLOW), texto?, botonId?, flowDatos?, providerMessageId` |
| `AsistenteConfirmo` | P1 | P2 | `asistenteId, diaEventoId?` |
| `AsistenteCancelo` | P1 | P2 | `asistenteId` |
| `AsistenteSolicitoBaja` | P1 | P2 | `telefono` |
| `FlowRespondido` | P1 | P2 | `asistenteId, flowId, datos` |
| `EstadoEntregaActualizado` | P1 | P2 | `providerMessageId, estado` |
| `AsistenteRegistrado` | P2 | P1 (`scheduling`) | `asistenteId, eventoId, diaEventoIds[]` |
| `AsistenteConfirmado` | P2 | P1 (`scheduling`) | `asistenteId, diaEventoIds[]` |
| `AsistenteEstadoCambiado` | P2 | P1 (`scheduling` cancela si CANCELADO/BAJA) | `asistenteId, de, a` |
| `TicketEmitido` | P2 | P1 (`scheduling` programa el envío del QR) | `asistenteId, diaEventoId, ticketId` |

Regla: P1 **nunca escribe** en tablas de P2; publica evento. P2 **nunca envía** WhatsApp; publica evento o llama al puerto.

### 2.4 Puertos (`src/main/java/com/renaser/crm/renaser_crm/shared/ports/`) — interfaces Java

| Puerto | Implementa | Consume | Firma |
|---|---|---|---|
| `WhatsAppGateway` | P1 | P1 scheduling, P2 api | `sendTemplate(to, plantilla, params)`, `sendImage(to, png, caption)`, `sendLocation(to, lat, lng, nombre)`, `sendText(to, texto)` → `providerMessageId` |
| `ChannelPolicy` | P1 | P2 policy | `ventanaAbierta(conversacionId)`, `estadoDe(plantilla)`, `tierPermite(destinatariosHoy)` |
| `PolicyGate` | P2 | P1 scheduling, P1 agentclient, P2 api | `Decision evaluar(SolicitudEnvio{telefono, plantilla?, texto?, origen})` → `AUTORIZADO\|RECHAZADO(motivo)\|SUPRIMIDO(motivo)\|DIFERIDO` |
| `TicketSigner` | P2 | P2 ticketing, P2 api | `sign(asistenteId, diaEventoId, exp)` → token · `verify(token)` → `Optional<TicketClaims>` |
| `EventConfigSource` | P2 | P1 scheduling, P2 | `load(slug)` → `EventConfig{dias[], recordatoriosMin[], qrMin, encuestaPostMin, topeMensajesDia, plantillas{}}` |
| `AgentClient` | P1 | P1 whatsapp | `Optional<AgentResult> invoke(AgentRequest)` — `empty` = usar fallback |

### 2.5 Plantillas (`contracts/templates.md`) — P1 registra, P1 scheduling y P2 usan los nombres exactos

| Nombre | Variables (orden) | Categoría | Extra |
|---|---|---|---|
| `confirmacion_registro` | `{{1}} nombre, {{2}} evento, {{3}} fecha` | Utility | botones `CONFIRMO` / `NO_PODRE` |
| `recordatorio_evento` | `{{1}} nombre, {{2}} evento, {{3}} tiempoRestante, {{4}} sede` | Utility | reutilizable −2h/−1h |
| `ubicacion_evento` | `{{1}} nombre, {{2}} evento` | Utility | + `sendLocation` |
| `qr_acceso` | `{{1}} nombre, {{2}} evento` | Utility | header IMAGE |
| `encuesta_post_evento` | `{{1}} nombre, {{2}} evento` | Utility | botón abre Flow `feedback_evento` |

Flows: `seleccion_dias` (checkbox por día → `FlowRespondido.datos.dias[]`), `feedback_evento` (calificacion 1–5, bien, mejorar).
Texto de baja obligatorio en todas: `Responde BAJA para dejar de recibir estos mensajes.`

### 2.6 Token QR (`contracts/ticket-format.md`) — P2 firma, P3 verifica

`token = base64url(payload) + "." + base64url(firma)` · payload JSON `{v:1, t: ticketId, a: asistenteId, d: diaEventoId, e: expEpochSeconds}` · firma Ed25519 sobre los bytes del payload · **sin nombre ni teléfono**. El escáner verifica firma + `e` localmente (Web Crypto), luego `POST /api/checkin/scan`. `exp` = fin del día del evento.

### 2.7 Vault (`contracts/vault-schema.md`)

```yaml
# vault/eventos/<slug>.md
---
slug: congreso-ia-2026
nombre: Congreso IA Lima
sede: Centro de Convenciones
lat: -12.09
lng: -77.03
dias: [ { fecha: 2026-10-20, inicio: "09:00", fin: "18:00" } ]
cierre_registro_min: 15
recordatorios_min: [120, 60]
qr_min: 30
encuesta_post_min: 60
tope_mensajes_dia: 4
plantillas: { confirmacion: confirmacion_registro, recordatorio: recordatorio_evento,
              ubicacion: ubicacion_evento, qr: qr_acceso, encuesta: encuesta_post_evento }
---
```
`vault/faq/<slug>/*.md`: notas libres con frontmatter `{tema, intencion: CONSULTAR_UBICACION|CONSULTAR_HORARIO}`.

### 2.8 Esquema `V1__schema.sql` — dueño de cada tabla

| Tabla | Dueño | Tabla | Dueño |
|---|---|---|---|
| `evento`, `dia_evento`, `asistente`, `inscripcion_dia` | P2 | `whatsapp_inbox`, `whatsapp_outbox`, `conversacion`, `mensaje` | P1 |
| `consentimiento`, `supresion_global` | P2 | `plantilla`, `ventana_servicio`, `numero_whatsapp` | P1 |
| `ticket_checkin`, `escaneo` | P2 | `envio_programado` | P1 |
| `auditoria` | P2 (todos escriben vía servicio de P2) | esquema `langgraph.*` | P4 |

Claves que garantizan integración sin duplicados: `whatsapp_inbox.provider_message_id UNIQUE`, `escaneo.ticket_id UNIQUE`, `envio_programado (asistente_id, dia_evento_id, plantilla) UNIQUE`, `supresion_global.telefono_normalizado UNIQUE`, `asistente (telefono_normalizado, evento_id) UNIQUE`.

---

## 3. Los fakes — lo que permite trabajar sin esperar

Todos activos bajo perfil `dev`. Se escriben en la hora 0 y viven en la carpeta del **dueño del puerto**.

| Fake | Escribe | Comportamiento |
|---|---|---|
| `FakeWhatsAppGateway` | P1 | loguea `[FAKE WA] → to \| plantilla \| params`, devuelve id ficticio |
| `FakeChannelPolicy` | P1 | ventana abierta, todo aprobado, tier ok |
| `FakeAgentClient` | P1 | devuelve `FUERA_DE_ALCANCE`, `handoff=true` |
| `AllowAllPolicyGate` | P2 | siempre `AUTORIZADO` (se reemplaza el día 1 por el real) |
| `StubTicketSigner` | P2 | firma real desde el día 1 (es trivial); stub solo la hora 0 |
| `FakeEventConfigSource` | P2 | devuelve un `EventConfig` fijo con offsets en **minutos** |
| Controllers con datos sembrados | P2 | `api/` responde con 3 asistentes fijos — **primera hora** |
| `agent-service` respuesta fija | P4 | `/agent/invoke` → `FUERA_DE_ALCANCE` — **primera hora** |
| `crm-ui` contra OpenAPI | P3 | cliente generado; corre contra los controllers sembrados |

---

## 4. Actividades por persona y punto de control

### HORA 0 (14 sep, 90 min, los cuatro en la misma mesa)
Se escribe y se mergea a `main`, en este orden:
1. Esqueleto del monorepo + `docker-compose.yml` + `.env.example` (P2 teclea, todos miran)
2. `contracts/*` completo (este documento §2, pasado a archivos) — todos leen y aprueban
3. `pom.xml` con **todas** las dependencias
4. `V1__schema.sql`
5. `shared/ports/*` + `shared/events/*` (interfaces y records vacíos de lógica)
6. Todos los fakes de §3
7. `application-dev.yml`
8. `agent-service/app.py` con respuesta fija (P4)
9. `crm-ui` generado desde el OpenAPI (P3)

**CP0 — hora 2:** `docker compose up`, `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`, `uvicorn app:app`, `ng serve`: los cuatro procesos arrancan y `GET /health` de cada uno responde.

### DÍA 1 (14 sep, resto)

| P1 | P2 | P3 | P4 |
|---|---|---|---|
| App Meta + Test Business Account | Controllers sembrados en `main` (**primera hora**) | Cliente generado + lista de asistentes contra datos sembrados | Esquemas Pydantic = espejo del OpenAPI |
| 5 números confirmados | Entidades JPA + repos sobre V1 | Detalle de asistente | Grafo mínimo: guard → clasificar → router → guard |
| Token system user sin expiración | `intake/`: `POST /api/intake` real con consentimiento en la misma transacción | Escáner: cámara + lectura de QR (sin verificar aún) | Clasificador con salida estructurada, lista cerrada |
| **5 plantillas a revisión** | Máquina de estados + `BAJA` terminal + `auditoria` | Panel de métricas contra endpoint sembrado | Nodo handoff |
| Webhook: verificación, firma, inbox, **suscribir `messages`**, ACK 200 | `PolicyGate` real (6 pasos; 4–6 vía `ChannelPolicy`) | | |
| `scheduling/`: tabla + worker + regla de envío tardío + supresión + cancelación, **contra `FakeWhatsAppGateway`** | `TicketSigner` Ed25519 + `GET /clave-publica` | | |
| Escucha `AsistenteRegistrado/Confirmado/EstadoCambiado/TicketEmitido` | Publica esos 4 eventos | | |

**CP1 — día 1, 18:00 — esqueleto andante con fakes (obligatorio, los cuatro):**
`POST /api/intake` real → `AsistenteRegistrado` → scheduling programa (offsets en minutos del `FakeEventConfigSource`) → worker pasa por `PolicyGate` real → `FakeWhatsAppGateway` loguea los 4 envíos en orden → UI muestra al asistente con su estado → `POST /agent/invoke` responde fijo. **Si esto no pasa, nadie construye nada nuevo hasta que pase.**

### DÍA 2 (15 sep)

| P1 | P2 | P3 | P4 |
|---|---|---|---|
| `CloudApiWhatsAppGateway` real (texto, imagen, ubicación) → cambiar perfil | `POST /checkin/scan` + `/lote` + `/manual` con `escaneo.ticket_id UNIQUE` | Escáner: **verificación Ed25519 local** con la clave pública + `exp` | `nodo_conocimiento` (horario, ubicación desde contexto + `vault/faq`) |
| Parseo webhook → publica `AsistenteConfirmo/Cancelo/SolicitoBaja/FlowRespondido` | Escucha eventos de P1 y transiciona estados | Tres estados a 2 m + cola offline (IndexedDB) + `/scan/lote` | `nodo_accion` (propone acciones) |
| `ChannelPolicy` real (plantilla, ventana, tier) | `EventConfigSource` real leyendo `vault/eventos` | `POST /reenviar-qr` y check-in manual con motivo en la consola | `output_guard` completo |
| `agentclient/`: `MensajeEntranteRecibido` → contexto → `POST /agent/invoke` (timeout 5 s) → **fallback** → `PolicyGate` → envío | `NO_SHOW` al cierre · `GET /metricas` real | | Checkpoints Postgres esquema `langgraph` |
| Flows `seleccion_dias` + `feedback_evento` publicados | | | `POST /agent/feedback/resumen` → escribe `vault/resumenes` |
| Script `demo-minutos`: crea evento que empieza en 6 min con offsets 4/3/2 min | | | |

**CP2 — día 2, 13:00 — canal real:** un registro real desde la landing (o `curl` al intake) produce un WhatsApp real de `confirmacion_registro` en un celular; tocar *Confirmo* cambia el estado en la UI.

**CP3 — día 2, 19:00 — ciclo completo real con `demo-minutos`:** registro → confirmación → (supresión del −2h) → recordatorio + ubicación → QR → escaneo en la puerta (modo avión) → estado `ASISTIO` → encuesta → resumen en el vault. Más: *No podré* borra los pendientes; "¿me recomiendas un restaurante?" → handoff; agente apagado → fallback responde.

**Punto de corte del agente:** si a las 13:00 del día 2 el clasificador no está fino, P4 congela y la demo usa lo que exista + fallback.

### DÍA 3 (16 sep, mañana)
**CP4 — ensayo completo ×2 sin tocar código.** Solo se corrigen fallos que aparezcan en el ensayo. Integrador del día: **P2**.

---

## 5. Entregables al aprobar este plan (lo que escribo al repo)

1. `docs/13-plan-integracion.md` — este documento
2. `contracts/openapi-crm.yaml`, `openapi-agent.yaml`, `events.md`, `templates.md`, `ticket-format.md`, `vault-schema.md`
3. Esqueleto de carpetas de §1 con un `README.md` por carpeta: dueño, qué contiene, qué puerto expone/consume
4. `docker-compose.yml` (Postgres con los dos esquemas y dos usuarios) + `.env.example`
5. `vault/eventos/demo.md` con el frontmatter de §2.7 y offsets en minutos

Sin código de negocio: solo lo que congela la unión.

---

## 6. Verificación

- **CP0:** los cuatro procesos levantan y responden `/health`.
- **CP1:** con `--spring.profiles.active=dev`, un `curl POST /api/intake` produce en el log exactamente 4 líneas `[FAKE WA]` en el orden confirmación → recordatorio → ubicación → qr, y la UI lista al asistente.
- **CP2:** WhatsApp real recibido en un número de prueba; el botón cambia el estado.
- **CP3:** `demo-minutos` completa el ciclo en < 10 min; el escáner valida con modo avión; *No podré* deja `envio_programado` de esa persona en `CANCELADO`; agente apagado ⇒ respuesta de fallback en < 5 s.
- **Contratos:** `crm-ui/core/api` regenerado desde el OpenAPI compila sin cambios manuales; `agent-service/schemas.py` valida el JSON de ejemplo de `openapi-agent.yaml`.
