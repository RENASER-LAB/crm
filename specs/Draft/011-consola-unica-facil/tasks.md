---
description: "Tareas de la spec 011: consola única y fácil de usar"
---

# Tasks: Consola única y fácil de usar

**Input**: `specs/Draft/011-consola-unica-facil/` — [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts), [quickstart.md](quickstart.md)

**Tests**: cada tarea lleva sus pruebas (las de la bandeja aparte se **portan**, ver research R1) y termina con su
**Verifica**. La constitución exige `./mvnw verify`, `npm --prefix crm-ui test` y `uv run pytest` en verde.

**Organización**: por historia (US1–US5) y, aparte, por **frente** (F1–F5) con propiedad de archivos disjunta para
trabajar con varios agentes a la vez. Cada tarea dice su frente entre llaves, p. ej. `{F2}`.

## Format: `[ID] [P?] [Story] {Frente} Descripción con ruta · Verifica`

Abreviaturas de rutas (desde la raíz del repo):
`J/` = `src/main/java/com/renaser/crm/renaser_crm/` · `JT/` = `src/test/java/com/renaser/crm/renaser_crm/` ·
`CS/` = `conversation-service/src/renaser_conversacion/` · `CST/` = `conversation-service/tests/` ·
`UI/` = `crm-ui/src/app/` · `LS/` = `landing-service/` · `S11/` = `specs/Draft/011-consola-unica-facil/`

Comandos de verificación:
- **MVN** = `./mvnw verify` (los IT con Postgres usan `TEST_CRM_JDBC_URL` → 15435; **nunca 5433/5434**)
- **NG** = `npm --prefix crm-ui test` (vitest)
- **PY** = `(cd conversation-service && uv run pytest)`
- **ESC** = los 112 escenarios `conversation-service/tools/escenarios_whatsapp.py`, **sin y con `--con-evento`** (comandos en [quickstart §1](quickstart.md)); 112/112 en ambos
- **LST** = `npm --prefix landing-service/panel test`

Reglas para todos: commits `tipo(alcance): …` sin líneas de atribución (hay hook); sin push, PR ni producción;
migraciones solo aditivas; textos en español llano; reglas de interacción de [research R13](research.md).

---

## Frentes en paralelo

Ningún archivo pertenece a dos frentes. Si un frente necesita algo de un archivo ajeno, lo **importa** (no lo edita)
o espera la tarea del dueño indicada en «Depende de».

| Frente | Qué hace | Archivos que le pertenecen (solo él los edita) | Arranca | Depende de |
|---|---|---|---|---|
| **F1 Puente CRM↔bot** | Proxy `/api/bandeja/**`, cliente del bot, credencial `"eventos":"*"`, cambios del bot (plantillas, TOMAR fuera de ventana, filtro de seguimientos), contratos y cliente generado | `J/conversationclient/{BandejaConversacion,BandejaPropiedades,BandejaFalsa,IntegracionCredenciales,ConversationClient}.java`, `J/api/BandejaController.java`, `JT/conversationclient/**`, `JT/api/BandejaControllerIT.java`, `JT/integracion/CredencialEventosIT.java`, `conversation-service/src/**`, `conversation-service/tests/**`, `contracts/openapi-crm.yaml`, `contracts/openapi-conversation.yaml`, `contracts/openapi-chatbot-integration.yaml`, `UI/core/api/**` (generado) | **Ya** | — |
| **F2 Conversaciones** | La pantalla «Conversaciones» con pestañas Bandeja/Historial, toma, respuesta, plantillas, contador, campana, base de interacción | `UI/features/conversations/**`, `UI/core/conversaciones/**`, `UI/shared/id.ts` (+spec), `UI/app.ts`, `UI/app.html`, `UI/app.spec.ts`, `crm-ui/src/index.html`, `crm-ui/src/styles.scss` | **Ya** (T004, T012–T014 contra el contrato y `npm --prefix crm-ui run mock`) | T002 (modelos generados); T011 para probar contra el bot |
| **F3 Lo que sabe el bot, seguimiento y métricas** | FAQ en el CRM y su feed, seguimiento en la ficha, tarjeta en Inicio, métricas del bot en KPIs, datos de campaña en el feed | `J/conocimiento/**` (nuevo), `JT/conocimiento/**`, `J/conversationclient/PublicacionesConversacion.java`, `JT/integracion/PublicacionesConversacionIT.java`, `UI/features/contactos/**`, `UI/features/settings/**`, `UI/features/kpis/**`, `UI/features/inicio/**`, `UI/core/kpis/**`, `UI/core/navegacion/**`, `UI/core/seguimientos/**` (nuevo), `UI/core/conocimiento/**` (nuevo) | Tras T002 (UI) y T003 (Java) | T002, T003; T008 y T011 para probar; T012 (importa `bandeja-api.ts`) para T023 |
| **F4 Alta de evento y campaña** | V37, alta en una pantalla, lista para publicar, publicar, borradores IA, otra landing, generador de landings | `src/main/resources/db/migration/V37__consola_unica.sql`, `J/campanas/**`, `J/attendee/{Evento,GestionEventos,CoordenadasDeMaps}.java`, `J/api/EventosAdminController.java`, `J/landingclient/**` (nuevo), `JT/campanas/**`, `JT/landingclient/**`, `JT/attendee/**`, `UI/features/eventos/**`, `UI/features/campanas/**`, `UI/core/eventos/**`, `UI/core/campanas/**`, `UI/app.routes.ts`, `landing-service/**`, `e2e/maestro/**` | **Ya** (T003 primero) | T002 (contrato); T040 para la prueba real de US3 |
| **F5 Despliegue, retiro y gobierno** | Credenciales y variables de despliegue, lista de paridad, retiro de la bandeja aparte y del 8443, documentación, enmienda de la constitución | `deploy/**`, `conversation-ui/**`, `e2e/playwright/**`, `conversation-service/tools/e2e_bandeja_maestro.py`, `README.md`, `.gitignore`, `docs/**`, `.specify/memory/constitution.md`, `specs/Draft/004-rediseno-panel-crm/tasks.md`, `JT/redes/TiktokVueltaIT.java`, `S11/checklists/paridad.md` (nuevo) | **Ya** (T001, T005) | Retiro (T051–T055): US1 completa (F1+F2+F3) |

Orden recomendado: **F1 (T002) y F4 (T003) primero**, porque desbloquean a los demás; F2 y F5 arrancan en paralelo
desde el minuto cero; F3 entra en cuanto existan T002 y T003. El retiro (F5) es lo último y solo con 34/34 en la
lista de paridad.

---

## Phase 1: Setup

**Purpose**: línea base y lista de paridad antes de tocar nada.

- [X] T001 {F5} Crear `S11/checklists/paridad.md` con las 34 filas de research R1 (función · destino azul · casilla «comprobada») y la línea base de hoy en `integracion/local`: resultado de MVN, NG, PY y ESC (sin y con evento) · Verifica: los cuatro comandos corren y su resultado queda anotado

---

## Phase 2: Foundational (bloquea a todas las historias)

- [X] T002 {F1} Contrato primero: copiar a `contracts/openapi-crm.yaml` las rutas de `S11/contracts/bandeja-crm.yaml`, `S11/contracts/alta-campana-crm.yaml` y `S11/contracts/conocimiento-crm.yaml` (incluidos los cambios a `PUT /api/admin/campanas/{id}` y `POST /api/admin/campanas/{id}/variantes`), y regenerar `UI/core/api/` con `npm --prefix crm-ui run api:gen` · Verifica: `npm --prefix crm-ui run build` y NG
- [X] T003 [P] {F4} Migración `src/main/resources/db/migration/V37__consola_unica.sql`, solo aditiva, exactamente según [data-model.md](data-model.md): `evento.quien_dirige` (2–120), `evento.quien_dirige_rol` (≤ 80); `campana.ciudad`, `cupos` (null = «sin límite»), `modalidad` (not null default `'PRESENCIAL'`, check `PRESENCIAL|VIRTUAL|MIXTA`), `acceso` (not null default `'GRATIS'`, check `GRATIS|PAGO`), `precio` numeric(10,2) (check: `acceso='PAGO'` ⇒ `precio>0` y `enlace_pago` no nulo), `moneda`, `enlace_pago`, `como_llegar` (≤ 1000), `quien_dirige`, `hora_registro`, `version` bigint not null default 0; tablas `crm.borrador_ia` (UUIDv7, `tipo` `LANDING|FLYER`, `estado` `EN_COLA|PREPARANDO|LISTO|FALLIDO`, `intentos` default 0, única por campaña+variante+tipo no terminal), `crm.alta_idempotencia` (`clave` uuid PK, `huella`, ids creados) y `crm.conocimiento_faq` (`pregunta` 5–300, `palabras` text[] 1–100, `respuesta` 5–2000, `revision` default 1, `retirada` default false, `aprobada_por`, `aprobada_en`, `importada_de`) · Verifica: MVN (Flyway valida en los IT)
- [X] T004 [P] {F2} Base de interacción: `UI/shared/id.ts` (UUIDv7, portado de `conversation-ui/src/app/id.ts`, con `UI/shared/id.spec.ts`: formato y orden temporal) y en `crm-ui/src/styles.scss` los tokens `--ease-out: cubic-bezier(0.23,1,0.32,1)`, `--ease-in-out: cubic-bezier(0.77,0,0.175,1)`, `--dur-rapida: 120ms`, `--dur-media: 200ms`; `:active` a `scale(0.97)` en botones y filas clicables; hover bajo `@media (hover:hover) and (pointer:fine)`; y la regla de `prefers-reduced-motion` (hoy `styles.scss:333-340` anula todo) cambiada para quitar `transform` y desplazamientos **conservando** opacidad y color (R13 reglas 2, 5, 8, 9) · Verifica: NG y `npm --prefix crm-ui run build`
- [X] T005 [P] {F5} Aprovisionamiento de la consola en el bot: sección «Consola del equipo» en `deploy/chatbot-una-base.md` y en `deploy/chatbot.remoto.sh` (alta del operador `consola` con `conversation-service/tools/operadores.py alta` y scopes `chat:read chat:assign chat:send followup:read followup:write`; credencial de servicio con `chat:read chat:assign chat:send followup:read followup:write metrics:read`, sin `channel:send` ni `knowledge:publish`, alargada a 365 días; `credencial_crm` escribe `"eventos":"*"`); variables `RENASER_CONVERSACION_BANDEJA_{HABILITADA,TOKEN,OPERADOR_ID,CUENTA_ID,TIMEOUT_MS}` en `deploy/compose.yaml` (servicio app) y `deploy/env.ejemplo`; `/api/bandeja*` dentro de `@interno` en `deploy/crm.caddy` · Verifica: `bash -n deploy/chatbot.remoto.sh`, `docker compose -f deploy/compose.yaml config -q`, y en local el alta crea operador y credencial en la base de ensayo 15434

**Checkpoint**: contrato, esquema y base de interacción listos; las historias pueden avanzar en paralelo.

---

## Phase 3: User Story 1 - Atender desde la consola (Priority: P1) 🎯 MVP

**Goal**: una sola pantalla «Conversaciones» que atiende al bot nuevo (Bandeja) y conserva el chat viejo
(Historial), más seguimiento en la ficha, FAQ en Ajustes y métricas del bot en KPIs: paridad 34/34 con la bandeja
aparte.

**Independent Test**: quickstart Q1–Q10 con el bot en local y una conversación derivada, sin abrir la aplicación
aparte.

### Bot (F1)

- [X] T006 [P] [US1] {F1} TOMAR con la ventana cerrada: en `CS/dominio/atencion.py` (hoy solo autoriza con la ventana abierta, l. ~139), si la persona pidió atención (estado previo `PENDIENTE_HUMANO` o `TOMADA` por el mismo responsable) crear autorización `SERVICIO` con evidencia `{proposito: atencion_humana_solicitada, message_id, solo_plantilla: true}` vigente 24 h desde la toma y devolver `subject_ref`/`authorization_ref`; pruebas en `CST/integration/test_api_conversaciones.py`: fuera de ventana + PENDIENTE_HUMANO → autoriza; AUTOMATICA fuera de ventana → no autoriza; texto libre → 422 `ventana_cerrada`; plantilla SERVICIO aprobada → 202; plantilla CAMPANA → `finalidad_plantilla_invalida` · Verifica: PY
- [X] T007 [P] [US1] {F1} `GET /v1/plantillas?account_id=` (scope `chat:read`): nuevo `CS/api/plantillas.py`, registro en `CS/api/app.py`, consulta en nuevo `CS/dominio/plantillas.py` (`plantilla_autorizada` con `estado='APROBADA'`, `valid_until>now()`, `finalidad='SERVICIO'`), modelo en `CS/dominio/contratos.py`; pruebas en `CST/integration/test_plantillas.py` (filtra estado, vigencia, finalidad y cuenta; 403 fuera de ámbito) · Verifica: PY
- [X] T008 [P] [US1] {F1} Filtros opcionales `conversation_id` y `abiertos` en `GET /v1/seguimientos`: `CS/api/seguimientos.py` y `CS/dominio/seguimiento.py` (cursor ligado a los filtros); pruebas en `CST/integration/test_seguimientos.py` · Verifica: PY
- [X] T009 [US1] {F1} Regenerar `contracts/openapi-conversation.yaml` con `conversation-service/tools/exportar_openapi.py` tras T006–T008 (debe coincidir con `S11/contracts/conversation-cambios.yaml`) · Verifica: `uv run pytest tests/contract/test_openapi.py`, PY completo y ESC

### Proxy del CRM (F1)

- [X] T010 [US1] {F1} Cliente del bot: `J/conversationclient/BandejaPropiedades.java` (`@ConfigurationProperties("renaser.conversacion.bandeja")`: `habilitada`, `token`, `operadorId`, `cuentaId`, `timeoutMs` 3000 por defecto; `base-url` reutiliza `renaser.conversacion.envios.base-url`), `J/conversationclient/BandejaConversacion.java` (Bearer; HTTPS salvo loopback, sin redirecciones, como `ConversationClient`; reenvía `Idempotency-Key`; distingue caída/timeout, rechazo de credencial y errores de dominio) y `J/conversationclient/BandejaFalsa.java` activa en `dev` (principio VI); pruebas en `JT/conversationclient/BandejaConversacionTest.java` con servidor HTTP falso · Verifica: MVN
- [X] T011 [US1] {F1} `J/api/BandejaController.java` con la **lista cerrada** de `S11/contracts/bandeja-crm.yaml` (cualquier otra ruta → 404): inyecta `account_id`, `operador_id` (atención) y `responsable` (seguimientos: solo `null` o consola); `GET /api/bandeja/pendientes` = `/v1/conversaciones?pending=true&limit=100` → `{total, hayMas, items≤muestra}`; `GET /api/bandeja/estado` con caché de 30 s; resuelve `?contacto=` a conversación por teléfono E.164; enriquece cada conversación con `contacto {id,nombre}` y `responsable` `CONSOLA|OTRA_PERSONA`; 401/403 del bot → **502 `bandeja_credencial`**, caída/timeout → **503 `bandeja_no_disponible`** (nunca 401); 409/422/429 pasan con su código; no guarda nada; prueba `JT/api/BandejaControllerIT.java` (inyección, mapeo de errores, ruta fuera de lista, enriquecimiento) · Verifica: MVN y ESC

### Consola «Conversaciones» (F2)

- [X] T012 [P] [US1] {F2} `UI/core/conversaciones/bandeja-api.ts` (+ `.spec.ts`): cliente de `/api/bandeja/**` con `UI/shared/id.ts` para `Idempotency-Key`; un reintento reusa clave y cuerpo; descarta respuestas tardías de otra consulta; 503/502 → error en llano sin cerrar la sesión (portar casos de `conversation-ui/src/app/api.spec.ts`) · Verifica: NG
- [X] T013 [P] [US1] {F2} `UI/features/conversations/presentacion.ts` (+ `.spec.ts`), portado de `conversation-ui/src/app/presentation.ts`: cuerpo por tipo, estado con icono **y** texto (Enviando, Aceptado, Entregado, Leído, «No salió», «Sin confirmar»), `puedeEnviar`, mensajes por código del bot, responsable «Consola del equipo»/«Otra persona»; texto sin interpretar HTML · Verifica: NG
- [X] T014 [P] [US1] {F2} `UI/features/conversations/avisos.ts` (+ `.spec.ts`), portado de `conversation-ui/src/app/conversaciones/avisos.ts`: demoradas > 15 min y fuera de horario en hora de Lima · Verifica: NG
- [X] T015 [US1] {F2} `UI/core/conversaciones/atencion-pendiente.ts` (+ spec): fuente `/api/bandeja/pendientes` cada 5 s con la pestaña visible y al volver a ella; «99+» si `hayMas`; con 503 conserva el último número y avisa «Sin conexión con el bot»; el título, el menú, el menú móvil y la campana lo reutilizan sin cambios (SC-005) · Verifica: NG
- [X] T016 [US1] {F2} `UI/core/conversaciones/filtros.ts` (+ spec): vistas de la Bandeja en llano — «Esperan a una persona» (por defecto, `pending=true`), «Tomadas», «Las atiende el bot», «Resueltas», «Postulantes» (`postulantes=solo`), búsqueda por teléfono — y las vistas actuales solo para «Historial»; todo en la URL; «Postulantes» viaja en la paginación · Verifica: NG
- [X] T017 [US1] {F2} `UI/features/conversations/conversation-list.ts` (+ spec): pestañas «Bandeja» | «Historial» con `UI/shared/ui/pestanas.ts`; Bandeja con `bandeja-api.ts`, «Cargar más» por cursor, sondeo a 5 s en pausa durante una acción incierta, fila con nombre del contacto (o teléfono), estado y responsable con `shared/ui/etiqueta`, hilo con «Ver mensajes anteriores», bloque de avisos (ventana, esperando, «la tiene otra persona», demoradas, horario), «Ver ficha» y «Programar seguimiento» (navega a `/contactos/:id?seguimiento=nuevo&conversacion=<id>`); los mensajes nuevos no mueven el hilo mientras se escribe («2 mensajes nuevos · Ver»); Historial = comportamiento actual, de solo lectura y sin caja de respuesta (FR-008); borrar `UI/features/conversations/bandeja-independiente.ts` y su spec, sus usos y el meta `renaser-bandeja-url` de `crm-ui/src/index.html` · Verifica: NG
- [X] T018 [US1] {F2} `UI/features/conversations/atencion.ts` (+ spec): «Tomar», «Devolver al bot», «Resolver» (confirmación dentro de la página), con `expected_revision` y `Idempotency-Key`; si se pierde la respuesta, «Verificar» reintenta con la misma clave y revisión; 409 recarga y conserva el borrador; montado en la cabecera del hilo de `conversation-list.ts` (portar los casos de toma de `conversation-ui/src/app/app.spec.ts`) · Verifica: NG
- [X] T019 [US1] {F2} `UI/features/conversations/responder.ts` (+ spec) y nuevo `UI/features/conversations/plantilla-aprobada.ts` (+ spec): cuerpo `SolicitudEnvio` (`subject_ref`, `authorization_ref`, `valid_until`, `expected_revision`, `request_id` = clave); burbuja optimista «Enviando»; no envía si cambió la revisión o la toma está pendiente; bloquea cambiar de conversación con un envío incierto; con la ventana cerrada explica por qué y ofrece solo las plantillas de `/api/bandeja/plantillas` con sus variables (FR-002, escenario 1.3); respuestas rápidas reutilizadas · Verifica: NG
- [X] T020 [US1] {F2} `UI/app.ts` y `UI/app.html` (+ `UI/app.spec.ts`): la campana lista las pendientes de `/api/bandeja/pendientes` con demoradas y horario; el estado del canal muestra «Bot pausado» desde `/api/bandeja/estado` · Verifica: NG

### Seguimiento, FAQ y métricas en pantallas existentes (F3)

- [X] T021 [P] [US1] {F3} `UI/core/seguimientos/seguimientos-api.ts` y `UI/features/contactos/seguimientos-persona.ts` (+ specs), portando `conversation-ui/src/app/seguimiento/reglas.ts` y `seguimiento.ts`: lista de la persona, crear (con `conversacion`), asignar a la consola, liberar, resolver, cancelar, reprogramar (solo vencimiento futuro), «Verificar» con la misma clave, 409 recarga sin reintentar; vencidos marcados solo si están abiertos · Verifica: NG
- [X] T022 [US1] {F3} Montar `seguimientos-persona` en `UI/features/contactos/contacto-ficha.ts` (+ spec) y abrir el alta con `?seguimiento=nuevo&conversacion=<id>` · Verifica: NG
- [X] T023 [US1] {F3} `UI/features/inicio/inicio-page.ts` (+ spec): la lista de pendientes pasa a `/api/bandeja/pendientes` (importa `UI/core/conversaciones/bandeja-api.ts` de T012) y se agrega la tarjeta «Seguimientos vencidos» que enlaza a la ficha · Verifica: NG
- [X] T024 [P] [US1] {F3} Métricas del bot: `UI/core/kpis/kpis.ts` (`metricasBot(desde, hasta)` sobre `/api/bandeja/metricas`) y sección «El bot» de `UI/features/kpis/kpis-page.ts` con lo de `conversation-ui/src/app/metricas/metricas.html`; costo desconocido como «sin dato» (nunca 0), latencia sin dato; `UI/features/metrics/metrics-panel.ts` no se toca (portar `metricas.spec.ts`) · Verifica: NG
- [X] T025 [P] [US1] {F3} FAQ en el CRM: `J/conocimiento/ConocimientoFaq.java`, `ConocimientoFaqRepository.java`, `GestionFaq.java` y `FaqAdminController.java` según `S11/contracts/conocimiento-crm.yaml` (`pregunta` 5–300, `palabras` 1–100 de 2–60, `respuesta` 5–2000; `Idempotency-Key`; `expectedRevision` → 409; retirar = `retirada=true`; auditoría `FAQ_PUBLICADA`/`FAQ_RETIRADA` con `aprobada_por`); prueba `JT/conocimiento/FaqAdminIT.java` · Verifica: MVN
- [X] T026 [US1] {F3} Feed: `J/conversationclient/PublicacionesConversacion.java` publica cada FAQ como `content.type=FAQ` (`palabras`, `respuesta`, sin caducidad), `external_entity=faq:<id>`, tombstone al retirar, y calcula `elBotLaConoce` desde `crm.conversacion_publicacion`; casos en `JT/integracion/PublicacionesConversacionIT.java` · Verifica: MVN y ESC (con una FAQ sembrada, el bot la usa)
- [X] T027 [US1] {F3} UI de FAQ: `UI/core/conocimiento/faq-api.ts` y `UI/features/settings/faq-bot.ts` (+ specs) como sección «Lo que el bot sabe en general» de `UI/features/settings/settings-page.ts` (mismo patrón que «Lo que el bot sabe» del evento; «El bot ya la conoce»); quitar «Base de conocimiento» de `PROXIMAMENTE` en `UI/core/navegacion/navegacion.ts` · Verifica: NG
- [X] T028 [US1] {F5} FAQ heredadas: contar en la base del bot las FAQ publicadas desde la bandeja aparte; si hay alguna, documentar e incluir en `deploy/chatbot-una-base.md` el paso único que las importa a `crm.conocimiento_faq` (`importada_de`) y las retira con un tombstone de su misma `source`/`external_entity` · Verifica: en local, tras el paso, el bot responde con la versión del CRM y no con la vieja

**Checkpoint**: quickstart Q1–Q10 en verde; MVN, NG, PY y ESC en verde. US1 es entregable sola (MVP).

---

## Phase 4: User Story 2 - Evento y primera campaña en una sola pantalla (Priority: P1)

**Goal**: «Nuevo evento» crea evento + campaña + landing en un paso; cada dato una vez; valores por defecto a la
vista con «Cambiar»; lenguaje llano.

**Independent Test**: quickstart Q11, Q12 y Q17.

- [X] T029 [P] [US2] {F4} Entidades: `J/attendee/Evento.java` (`quienDirige`, `quienDirigeRol`) y `J/campanas/dominio/Campana.java` (`ciudad`, `cupos`, `modalidad`, `acceso`, `precio`, `moneda`, `enlacePago`, `comoLlegar`, `quienDirige`, `horaRegistro`, `version`) con las reglas de [data-model.md](data-model.md): «si `acceso=PAGO`, `precio>0` y `enlace_pago` https obligatorios»; «`cupos` null = sin límite» · Verifica: MVN
- [X] T030 [US2] {F4} `J/campanas/aplicacion/AltaCampana.java` y `J/campanas/web/AltasAdminController.java` (`POST /api/admin/altas`): una transacción sobre `GestionEventos.crear`, `GestionCampanas.crear` y `GestionVariantes`; `Idempotency-Key` en `crm.alta_idempotencia` (misma clave y cuerpo → 200 con lo mismo; otro cuerpo → 409 `clave_reutilizada`); `eventoId` hereda nombre, programa y quién dirige; `copiarDe` copia todo menos los días (incluidos los datos del flyer); valores por defecto (slug, mensajería, plantillas, nombre de campaña «<ciudad> · <mes>», «Landing 1»); errores por campo en llano (fecha pasada, Maps roto, pago sin precio o enlace) → 422 `{campos}`; `dia_ocupado` → 409; auditoría `ALTA_COMBINADA`; prueba `JT/campanas/AltaCampanaIT.java` (incluye reintento sin duplicar) · Verifica: MVN
- [X] T031 [US2] {F4} `J/campanas/aplicacion/GestionCampanas.java` y `J/campanas/web/CampanasAdminController.java`: `PUT /api/admin/campanas/{id}` con campos nuevos y `expectedVersion` → 409 `version_obsoleta`; el flyer (`J/campanas/flyer/**`: `DatosDelFlyer`, ajustes) lee quién dirige, rol, cupos y modalidad de evento y campaña y deja de pedirlos; pruebas en `JT/campanas/` · Verifica: MVN
- [X] T032 [P] [US2] {F4} Clientes de la consola: `UI/core/campanas/campanas-api.ts` y `UI/core/eventos/gestion-eventos.ts` (+ specs) con `alta()`, `version` y los campos nuevos · Verifica: NG
- [X] T033 [US2] {F4} `UI/features/campanas/campana-form.ts` (+ spec): campos nuevos como filas «valor · Cambiar» (cupos «sin límite», modalidad «Presencial», acceso «Gratis» → precio y enlace si «De pago», cómo llegar, hora de registro, saludo de WhatsApp); una frase de ayuda por campo; error junto al campo sin borrar lo escrito; latitud y longitud solo desde Maps · Verifica: NG
- [X] T034 [US2] {F4} Nuevo `UI/features/eventos/alta-evento.ts` (+ spec) en la ruta existente `/eventos/nuevo` (`UI/app.routes.ts`): nombre, quién dirige, programa opcional + `campana-form` + «Preparar con IA» (marcado) + «Copiar de una campaña anterior» + «Usar un evento existente»; borrador local (`localStorage` en try/catch) y `Idempotency-Key` conservados al recargar; «Creando…» al instante; al terminar va a `/eventos/:id/campanas?campana=<id>` · Verifica: NG
- [X] T035 [US2] {F4} `UI/features/eventos/evento-editor.ts` y `UI/features/eventos/flujo-mensajes.ts` (+ specs): quitar `<details>Opciones avanzadas` (l. ~279-339) por filas «Tope diario: 8 mensajes · Cambiar», «Cierre del registro: 3 h antes · Cambiar», «Mensajes automáticos: los de siempre · Cambiar»; quién dirige y rol; quitar el texto d3 (l. ~273-274) y latitud/longitud a mano; un evento antiguo sin quién dirige se muestra igual · Verifica: NG
- [X] T036 [US2] {F4} `UI/features/campanas/campanas-evento.ts` (+ spec): «Nueva campaña» usa el alta con `eventoId` y no vuelve a pedir nombre, programa ni quién dirige; «landing» en vez de «variante» · Verifica: NG
- [X] T037 [US2] {F4} Lenguaje llano: nuevo `UI/features/campanas/lenguaje-llano.spec.ts` que renderiza alta, campaña, lista, `variante-detalle`, `enlace-whatsapp` y `aprobar` y falla si aparece «variante», «slug», «ruta», «identificador», «feed», «CORS», «HTML» o «mapeo»; corregir textos en `UI/features/campanas/**`, `UI/features/eventos/**` (p. ej. `aprobar.ts:RECORDATORIO_CORS`, el `(c:…)` de `enlace-whatsapp.ts`) y el mensaje de `J/campanas/aplicacion/Aprobacion.java` (`CORS`) · Verifica: NG y MVN
- [X] T038 [P] [US2] {F3} Datos de campaña en el feed: `J/conversationclient/PublicacionesConversacion.java` agrega a `facts` de CAMPANA ciudad, cómo llegar, acceso, precio y enlace de pago, y quién dirige efectivo (lee las columnas de V37 por SQL; `facts` es libre en `contracts/openapi-chatbot-integration.yaml`, sin cambio de contrato); caso en `JT/integracion/PublicacionesConversacionIT.java` · Verifica: MVN y ESC `--con-evento`
- [X] T039 [US2] {F4} Actualizar `e2e/maestro/01-crear-evento-solo-nombre.yaml`, `02-campana-con-fechas-y-sede.yaml` y `03-flujo-de-mensajes.yaml` a los textos e ids nuevos · Verifica: los flujos corren en local

**Checkpoint**: Q11, Q12 y Q17 en verde; MVN y NG.

---

## Phase 5: User Story 3 - Saber qué falta y publicar (Priority: P2)

**Goal**: «Lista para publicar» por campaña y «Aprobar y publicar» que enciende evento e inscripción; el bot
reconoce el evento sin pasos técnicos.

**Independent Test**: quickstart Q13 y Q14.

- [X] T040 [US3] {F1} `J/conversationclient/IntegracionCredenciales.java`: aceptar `"eventos":"*"`; `eventos()` y `evento(id)` contra `crm.evento` con caché de 30 s; pruebas en `JT/conversationclient/IntegracionCredencialesTest.java` y `JT/integracion/CredencialEventosIT.java` (un evento creado después de arrancar se puede inscribir sin reiniciar) · Verifica: MVN y ESC `--con-evento`
- [X] T041 [US3] {F4} `J/campanas/aplicacion/Preparacion.java` y `GET /api/admin/campanas/{id}/preparacion` en `J/campanas/web/CampanasAdminController.java`: piezas por landing (`Situaciones.motivos`, hallazgos), flyer (`ConsultaFlyer` + borrador), enlace y QR, evento publicado e inscripción, «el bot lo reconoce» (revisión vigente de `evento:<id>` en `crm.conversacion_publicacion`); cada pieza con estado, motivo en llano y acción; prueba `JT/campanas/PreparacionIT.java` · Verifica: MVN
- [X] T042 [US3] {F4} `J/campanas/aplicacion/PublicarCampana.java` y `POST /api/admin/campanas/{id}/publicar` en `CampanasAdminController.java`: exige `lista`; `publicarAhora=true` publica el evento (`GestionEventos`) y enciende la inscripción por WhatsApp solo si `acceso=GRATIS`; `false` deja todo listo (`CAMPANA_PREPARADA_SIN_PUBLICAR`); idempotente; 409 `faltan_piezas`; auditoría `CAMPANA_PUBLICADA`; prueba `JT/campanas/PublicarCampanaIT.java` (gratis y pago) · Verifica: MVN
- [X] T043 [US3] {F4} FR-012: `J/campanas/aplicacion/Aprobacion.java` (y `Situaciones`) rechaza mapear a días fuera de la campaña; `UI/features/campanas/aprobar.ts` solo ofrece los días de la campaña; pruebas en `JT/campanas/` y spec de `aprobar` · Verifica: MVN y NG
- [X] T044 [US3] {F4} Nuevo `UI/features/campanas/lista-publicar.ts` (+ spec) dentro de `UI/features/campanas/campanas-evento.ts`: cada pieza con icono y texto, motivo y botón (reutiliza `hallazgos.ts` para «Arreglar»/«Descartar con motivo», `aprobar.ts`, `enlace-whatsapp.ts` con QR, `vista-previa.ts`); «Aprobar y publicar» y «No publicar todavía» con confirmación en línea; en pago, «Se inscriben pagando por su enlace»; sondeo a 5 s solo mientras algo está en curso · Verifica: NG

**Checkpoint**: Q13 y Q14 en verde (incluida la inscripción por el enlace de WhatsApp tras «El bot ya lo reconoce»).

---

## Phase 6: User Story 4 - Borradores de landing y flyer con IA (Priority: P2)

**Goal**: al crear la campaña, la IA prepara landing y flyer en paralelo, con avance en palabras; nada se publica
solo.

**Independent Test**: quickstart Q15.

- [X] T045 [P] [US4] {F4} Nuevo `J/landingclient/GeneradorLandings.java`, `GeneradorLandingsPropiedades.java` y `GeneradorLandingsFalso.java` (activo en `dev`): crea el trabajo en el generador con el brief armado desde el CRM y `crm_variante_id`, sigue `GET /api/trabajos/:id`, traduce la etapa a texto llano y al terminar pide `POST /api/eventos/:evento/crm/publicar`; generador apagado → error inmediato «El diseñador de landings no está encendido»; prueba `JT/landingclient/GeneradorLandingsTest.java` con servidor falso · Verifica: MVN
- [X] T046 [P] [US4] {F4} Generador: `LS/panel/src/crm.ts` acepta el brief del CRM (fechas, sede y precios fijos) y un ponente sin foto cuando viene del CRM; `LS/panel/src/datos-evento.ts` deja sesiones y planes de solo lectura si la landing está vinculada al CRM; pruebas del panel · Verifica: LST
- [X] T047 [US4] {F4} `J/campanas/aplicacion/BorradoresIA.java`: al crear campaña o landing con «Preparar con IA», filas en `crm.borrador_ia`; flyer en hilo virtual con `GeneracionFlyer.generar` (idempotente por `idPeticion`; 422 `FaltanDatos` → `FALLIDO` con motivo); landing con `GeneradorLandings`; más de 15 min → `FALLIDO`; `POST /api/admin/campanas/{id}/borradores/{borradorId}/reintentar` (máx. 3) en `CampanasAdminController.java`; nunca publica; auditoría `BORRADOR_IA_LANZADO`/`BORRADOR_IA_FALLIDO`; la pieza aparece en `Preparacion`; prueba `JT/campanas/BorradoresIAIT.java` con los falsos · Verifica: MVN
- [X] T048 [US4] {F4} En `UI/features/campanas/lista-publicar.ts` y `UI/features/campanas/vista-previa.ts` (+ specs): avance en palabras por borrador, revisar el que termine primero, «Reintentar» y «Subir landing hecha afuera»; fechas, sede y precio como datos fijos de la campaña («se cambian en la campaña»); desmarcar «Preparar con IA» no genera nada · Verifica: NG

**Checkpoint**: Q15 en verde.

---

## Phase 7: User Story 5 - Otra landing para otro anuncio (Priority: P3)

**Goal**: segunda landing a un clic, con enlace propio y resultados por landing.

**Independent Test**: quickstart Q16.

- [X] T049 [US5] {F4} `J/campanas/aplicacion/GestionVariantes.java` y `POST /api/admin/campanas/{id}/variantes` en `CampanasAdminController.java`: `nombre` opcional («Landing N»), `Idempotency-Key`, `prepararConIA` lanza `BorradoresIA`; hereda todo de la campaña; prueba en `JT/campanas/` · Verifica: MVN
- [X] T050 [US5] {F4} Botón «Otra landing para otro anuncio» en `UI/features/campanas/lista-publicar.ts` (un clic, nombre opcional en línea, la fila aparece al instante) y resultados por landing en `UI/features/campanas/embudo-campana.ts` con etiquetas llanas (+ specs) · Verifica: NG

**Checkpoint**: Q16 en verde.

---

## Phase 8: Polish, retiro y gobierno

- [X] T051 {F5} Paridad: correr quickstart Q1–Q10 y marcar las 34 filas en `S11/checklists/paridad.md`. **Puerta**: sin 34/34 no se empieza T052 · Verifica: 34/34 marcadas con evidencia
- [X] T052 {F5} Retiro de la bandeja aparte: borrar `conversation-ui/`; quitar `.gitignore:53` y `README.md:9`; bloque `:8443` de `deploy/Caddyfile.chatbot` (conservar l. 12-17: `/v1` y `/health` del bot en el dominio principal) y la bandeja de `deploy/conversation.Caddyfile`; puerto 8443 y `BANDEJA_DIST` de `deploy/compose.yaml` y `deploy/conversation-prod.compose.yaml`; `DOMINIO_BANDEJA` y afines de `deploy/env.ejemplo` y `deploy/conversation.env.ejemplo`; `copiar_bandeja` y sus usos en `deploy/chatbot.remoto.sh` y `deploy/encender-chatbot.sh`; `conversation-service/tools/e2e_bandeja_maestro.py`; `e2e/playwright/` (portar a la consola los casos de postulantes y borrar `tests/bandeja.spec.ts`) · Verifica: el `git grep` de quickstart §4, `docker compose -f deploy/compose.yaml config -q`, `bash -n` de los scripts, NG y PY
- [X] T053 [P] {F5} Documentación: `deploy/chatbot-una-base.md`, `deploy/chatbot-operacion.md` y `deploy/chatbot-corte-retorno.md` (se atiende desde la consola; paso de corte: devolver al bot las conversaciones tomadas por operadores de la 8443, porque darían `responsable_ajeno`), `deploy/landings.md`, el comentario de `JT/redes/TiktokVueltaIT.java:191`, y una nota en `specs/Draft/004-rediseno-panel-crm/tasks.md` de que T031–T036 y T040–T041 las reemplaza la spec 011 · Verifica: MVN
- [X] T054 [P] {F5} Enmienda de la constitución a **3.0.0 (MAJOR)** en `.specify/memory/constitution.md`: nuevo texto del principio VIII (research R12), Sync Impact Report (2.0.1 → 3.0.0, motivo: decisión del dueño del 14/10 de una sola consola y retiro de la 8443; plantillas y documentos afectados: `deploy/chatbot-*.md`, `specs/Draft/002-chatbot-independiente/` como histórico), `Last Amended: 2026-10-14` · Verifica: el plan de la 011 ya no tiene excepciones sin enmienda (Complexity Tracking)
- [X] T055 {F5} Cierre: MVN, NG, PY y ESC (sin y con evento) en verde; quickstart Q1–Q18 completo; revisión R13 en los archivos tocados (`git diff main --name-only -- crm-ui | xargs grep -n "transition: all\|ease-in[^-]\|scale(0)"` vacío; sin animación en acciones frecuentes; nada de spinners sin texto; 1366 px sin desplazamiento lateral) · Verifica: todo en verde y anotado en `S11/checklists/paridad.md`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (T001)**: sin dependencias.
- **Foundational (T002–T005)**: T002 (contrato) bloquea los clientes de la consola de F2, F3 y F4; T003 (V37) bloquea el Java de F3 y F4; T004 y T005 no bloquean, pero conviene tenerlos antes de US1.
- **US1 (T006–T028)**: tras T002–T005. Dentro: T006–T008 → T009; T010 → T011; T012–T014 → T015–T020; T021 → T022; T012 → T023; T025 → T026 → T027 → T028.
- **US2 (T029–T039)**: tras T002 y T003. T029 → T030 → T031; T032 → T033 → T034–T036 → T037; T038 tras T003.
- **US3 (T040–T044)**: T041 tras T030; T042 tras T041; T044 tras T041–T043; la prueba real de Q13 necesita T040.
- **US4 (T045–T048)**: T047 tras T045 y T030; T048 tras T044 y T047.
- **US5 (T049–T050)**: T049 tras T047; T050 tras T044.
- **Polish (T051–T055)**: T051 tras US1 completa; T052 tras T051; T053 y T054 en paralelo con T052; T055 al final.

### User Story Dependencies

- **US1 (P1)**: independiente de US2–US5.
- **US2 (P1)**: independiente de US1.
- **US3 (P2)**: usa el alta de US2 (T030) para tener campañas que preparar.
- **US4 (P2)**: usa la lista de US3 (T044) para mostrar el avance.
- **US5 (P3)**: usa `BorradoresIA` (US4) y la lista (US3).

### Parallel Opportunities

- Desde el minuto cero: F1 (T002, luego T006–T008 y T010), F2 (T004, T012–T014), F4 (T003, T029), F5 (T001, T005).
- Tras T002 + T003: F3 completo (T021, T024, T025 en paralelo).
- US1 y US2 avanzan a la vez sin compartir archivos.

---

## Parallel Example: User Story 1

```bash
# F1, bot, tres archivos distintos:
Task: "T006 TOMAR con la ventana cerrada en conversation-service/src/renaser_conversacion/dominio/atencion.py"
Task: "T007 GET /v1/plantillas en conversation-service/src/renaser_conversacion/api/plantillas.py"
Task: "T008 filtros de seguimientos en conversation-service/src/renaser_conversacion/api/seguimientos.py"
# F2, consola, a la vez:
Task: "T012 bandeja-api.ts"  ·  Task: "T013 presentacion.ts"  ·  Task: "T014 avisos.ts"
# F3, a la vez:
Task: "T021 seguimientos-persona.ts"  ·  Task: "T024 métricas en KPIs"  ·  Task: "T025 FAQ en J/conocimiento/"
```

## Parallel Example: User Story 2

```bash
Task: "T029 entidades Evento y Campana (F4)"
Task: "T032 clientes campanas-api.ts y gestion-eventos.ts (F4)"
Task: "T038 datos de campaña en el feed (F3)"
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. T001–T005.
2. US1 (T006–T028) con F1, F2 y F3 en paralelo.
3. **Validar**: quickstart Q1–Q10, MVN, NG, PY, ESC. Con eso el equipo ya atiende desde la consola.

### Incremental Delivery

1. US1 → paridad → (F5 puede preparar el retiro, sin ejecutarlo).
2. US2 (en paralelo con US1 desde el inicio) → Q11, Q12, Q17.
3. US3 → Q13, Q14. US4 → Q15. US5 → Q16.
4. Phase 8: paridad 34/34 → retiro de la 8443 → enmienda 3.0.0 → cierre. Un único PR a `main` lo decide el dueño
   (fuera de estas tareas).

### Parallel Team Strategy

Un agente por frente (F1–F5) con la tabla de [Frentes en paralelo](#frentes-en-paralelo). Cada agente solo edita
sus archivos, corre la verificación de cada tarea y hace commit al terminarla. Las esperas entre frentes son las de
«Depende de»; mientras tanto, F2 y F3 trabajan contra el contrato con `npm --prefix crm-ui run mock`.

---

## Notes

- `[P]` = otro archivo y sin dependencias pendientes. `{Fn}` = frente dueño de los archivos.
- No se crea ninguna pantalla nueva: los componentes nuevos se montan en pantallas existentes.
- Fuera de alcance (spec, Assumptions): restos del bot antiguo en el feed (`ruta_activa`, d5) → rama de limpieza;
  publicar el flyer en Instagram; identidad por persona del equipo.
- Riesgos a vigilar: credencial del bot que vence (alargar a 365 días); cursores ligados a la credencial; dos
  campañas del mismo evento no pueden compartir fecha (`uq_dia_evento_fecha`); el generador de landings procesa de
  uno en uno (hasta 2,5 USD por diseño); «el bot lo reconoce» puede tardar hasta 60 s.
