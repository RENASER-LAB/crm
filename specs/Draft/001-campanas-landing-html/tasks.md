---
description: "Tareas v2 de Campañas con landing HTML por evento"
---

# Tasks: Campañas con landing HTML por evento (v2)

**Input**: `specs/Draft/001-campanas-landing-html/` (spec aprobada, plan v2, research, data-model,
contracts y quickstart)

**Tests**: se incluyen. La constitución VI exige tests de contrato (intake, `(slug)` y `(c:…)`) y
de regresión del bot.

**Rutas**: `J/` = `src/main/java/com/renaser/crm/renaser_crm/` · `T/` = `src/test/java/com/renaser/crm/renaser_crm/`
· `R/` = `src/main/resources/` · `UI/` = `crm-ui/src/app/`

**Carriles de ejecución** (archivos disjuntos, se ejecutan en paralelo con agentes en worktrees
tras la fase 2). Se indican en cada tarea:

- **[BE]**: `J/campanas/**` (salvo lo foundational), `J/intake/IntakeService.java`,
  `J/intake/SolicitudIntake.java`, `J/api/IntakeController.java`, `J/api/dto/IntakeRequest.java`,
  `J/api/ContactosService.java`/`ContactoFicha`, `R/application*.yaml` (bloque `renaser.campanas`).
- **[BOT]**: `J/agentclient/**`, `J/attendee/RespuestasDelBot*`, `RespuestaDelBot*`, `Interesados*`,
  `RecorridosDelBot*`, `J/intake/InscripcionPorWhatsApp.java`, `J/api/BotAdminController.java`,
  e `J/campanas/aplicacion/OrigenDelContactoDb.java` y `RutaDeCampana.java`.
- **[UI]**: `crm-ui/**`, `Dockerfile`.

## Phase 1: Setup

- [x] T001 Añadir `software.amazon.awssdk:s3` (BOM 2.34.5) y `org.jsoup:jsoup` 1.21.2 en `pom.xml`
- [x] T002 [P] `J/shared/Uuid7.java` + `T/shared/Uuid7Test.java`
- [x] T003 [P] Fixtures `src/test/resources/landings/{v8-hero,verde-v2}.html` y `T/campanas/Fixtures.java`

## Phase 2: Foundational (la hace el orquestador; bloquea los carriles)

- [x] T004 Reescribir `R/db/migration/V17__campanas.sql` según `data-model.md` v2: `campana`
  (`nombre` 1–120 caracteres, `UNIQUE (evento_id, nombre)`, `codigo` UNIQUE, `estado` IN
  (`ACTIVA`, `ARCHIVADA`), `dia_evento_id` NULL, `ruta_activa` DEFAULT false, `saludo_wa`),
  `campana_variante` (`nombre` 1–80 caracteres, `UNIQUE (campana_id, nombre)`, `codigo` UNIQUE,
  `estado` IN (`ACTIVA`, `ARCHIVADA`), `version_vigente`, `version_aprobada`, `mapeo` text
  DEFAULT '[]', `saludo_wa`, `duplicada_de`), `campana_version` (`UNIQUE (variante_id, numero)`,
  `bytes` 1…5242880), `campana_revision`, `campana_hallazgo` (CHECK de descarte),
  `campana_atribucion` (`canal`, `primera`, `desde_archivada`,
  `UNIQUE (asistente_id, campana_id, variante_id)`), más las columnas nullable en `bot_respuesta`,
  `bot_recorrido`, `interesado` e `inscripcion_chat`, y los índices
- [x] T005 Entidades y repositorios en `J/campanas/dominio/`: `Campana` (ACTIVA/ARCHIVADA, día,
  ruta, saludo), `Variante` (nueva: vigente, aprobada, mapeo, `aprobar(n)`, archivar), `Version`
  (se renombra desde `CampanaVersion`, con `variante_id`), `Revision`, `Hallazgo` (tipos v2),
  `Atribucion` (v2) y `CodigoPublico` (+ `CodigoPublicoTest`)
- [x] T006 Puertos `J/shared/ports/AtribucionSink.java`
  (`atribuir(asistenteId, eventoId, codigo, version, canal, utm)`,
  `Optional<Origen> ultimaDe(asistenteId)`) y `J/shared/ports/OrigenDelContacto.java`
  (`Optional<Origen> resolver(telefono, texto)`, `record Origen(eventoId, campanaId, varianteId,
  diaEventoId, fuente)`, `enum Fuente {CODIGO, ATRIBUCION, REGISTRO, INTERESADO, RECORRIDO}`,
  `static Optional<String> codigoEn(texto)` con el patrón de `contracts/bot-texto-campana.md`).
  Cada puerto lleva una implementación no-op como bean `@ConditionalOnMissingBean`
- [x] T007 `J/campanas/CampanasProperties.java` v2 (`api-base`, `bot` false,
  `revision-async` true, sin `base-publica`) + bloque en `R/application.yaml` y
  `revision-async: false` en `src/test/resources/application-test.yaml`
- [x] T008 Acciones v2 en `J/shared/audit/Acciones.java` (lista de `data-model.md`)
- [x] T009 Reajustar lo ya escrito a v2 (`GestionCampanas` provisional se borra; se conservan
  `LectorLanding`, `DetectorFechas`, `HuellaEvento`, `RevisorIa*`, `Almacen*` y `MapeoJson`),
  y dejar `./mvnw -q test` en verde (incluido `EstructuraModulithTest`). Commit de la base

**Checkpoint**: la base migra en H2, Modulith está en verde y existen los puertos. Arrancan los
tres carriles.

## Phase 3: US1 — Organizar, subir y ver (P1)

**Independent Test**: quickstart §1.

- [x] T010 [P] [US1] [BE] `J/campanas/revision/LectorLanding.java` + test
- [x] T011 [US1] [BE] `J/campanas/aplicacion/GestionCampanas.java`: crear, editar (nombre, día del
  mismo evento o 422, saludo), archivar (en cascada a las variantes)
- [x] T012 [US1] [BE] `J/campanas/aplicacion/GestionVariantes.java`:
  - crear, editar, archivar;
  - `subirVersion`: HTML ≤ 5 MB o 413, `.html` con `<html`/`<body` o 415; sha igual a la vigente →
    `sinCambios`; `FOR UPDATE` sobre la variante; almacén antes que la base y 502 si falla; crea
    la revisión `EN_CURSO` y publica `VersionPorRevisar`;
  - `duplicar(varianteId, campanaDestino, nombre)`: copia del objeto, sin descartes ni mapeo
- [x] T013 [US1] [BE] `J/campanas/montaje/MontadorLanding.java` + `GuionRegistro.java`:
  - port de `encauzar` e inyección desde `crm-ui/tools/construir-landing.mjs`, con reemplazos de
    texto;
  - añade `<meta viewport>` si falta;
  - modos `VISTA_PREVIA` (sin POST) y `FINAL`;
  - `registro.js` y `registro.css` en línea, leídos del classpath `static/landing/`. Si no están,
    un error claro en FINAL y un aviso en VISTA_PREVIA.

  Con `T/campanas/MontadorLandingTest.java`: fuera de los puntos tocados el HTML queda igual byte a
  byte, y dos montajes con las mismas entradas dan el mismo sha
- [x] T014 [US1] [BE] `J/campanas/web/CampanasAdminController.java` y
  `VariantesAdminController.java`: endpoints de US1 según `contracts/campanas-api.yaml` (listar y
  crear campañas del evento, detalle, editar, archivar, variantes, versiones multipart,
  vista previa en `text/plain` con attachment, duplicar), más `ManejadorCampanas`
  (`@RestControllerAdvice` limitado al paquete: 413, 415, 502 y 409 con `motivos`). En
  `R/application.yaml`, `spring.servlet.multipart.max-file-size`/`max-request-size: 6MB`
- [x] T015 [US1] [BE] `T/campanas/VariantesAdminControllerTest.java`: crear campaña con día ajeno
  → 422; subir → sin cambios → v2 → historial; 413 y 415; duplicar a otra campaña
- [x] T016 [P] [US1] [UI] `crm-ui/tools/construir-guion.mjs` → `public/landing/registro.js` +
  `registro.css` (los ESTILOS se mueven a `crm-ui/src/landing/estilos.css`, que comparte con
  `construir-landing.mjs`). Script `"landing:guion"`, encadenado desde `"landing"`, y `Dockerfile`
  lo ejecuta antes de `npm run build`
- [x] T017 [P] [US1] [UI] `crm-ui/src/landing/registro.ts`: `campana?: {codigo, version}` y
  `modo?: 'final' | 'vista-previa'` (sin POST y con un aviso). Envía `origen.campana`,
  `campana_version`, `utm_campaign` y `utm_content`. Se actualiza `registro.spec.ts`
- [x] T018 [P] [US1] [UI] Cliente `UI/core/campanas/campanas-api.ts` con los tipos del contrato
- [x] T019 [US1] [UI] `UI/features/campanas/`:
  - `campanas-evento.ts`: pestaña «Campañas» en el editor del evento; campañas con su día y sus
    variantes; crear, editar y archivar;
  - `variante-detalle.ts`: subir por arrastre, historial, duplicar;
  - `vista-previa.ts`: dos `<iframe sandbox="allow-scripts allow-forms" [srcdoc]>` **sin**
    `allow-same-origin`, a 1280 px escalado y a 390 px.

  Rutas `eventos/:id/campanas` y `variantes/:id` en `UI/app.routes.ts`
- [x] T020 [US1] [UI] `vista-previa.spec.ts`: el sandbox no incluye `allow-same-origin`

## Phase 4: US2 — Revisión que bloquea (P1)

**Independent Test**: quickstart §2.

- [x] T021 [P] [US2] [BE] `DetectorFechas` + test (10 casos, landings reales)
- [x] T022 [P] [US2] Agente `agent-service/.../revisar_landing/` + 14 tests; contrato fusionado en `contracts/openapi-agent.yaml`
- [x] T023 [P] [US2] [BE] `HuellaEvento`, `RevisorIa`, `RevisorIaHttp`, `RevisorIaFalso`, `RevisorIaConfig`
- [x] T024 [P] [US2] [BE] `J/campanas/revision/DetectorFormulario.java`: faltan `form`,
  `fullname`, `email` o `phone` → BLOQUEANTE `FORMULARIO_INCOMPLETO`, con la lista de lo que falta.
  Si falta `session` y la campaña no tiene día, también bloquea. Recibe `DatosEvento` + el día de
  la campaña (se amplía `DatosEvento` con `diaCampana`). Incluye test
- [x] T025 [P] [US2] [BE] `J/campanas/revision/DetectorDiaDeCampana.java`: si la campaña tiene día
  y ninguna mención cae en él → BLOQUEANTE `DIA_DE_CAMPANA_AUSENTE`. Si alguna opción del
  selector cae en otro día del evento → AVISO `OFRECE_OTROS_DIAS`, con las opciones afectadas.
  Incluye test con `v8-hero.html` y la campaña del día 16
- [x] T026 [US2] [BE] `J/campanas/revision/RevisorLanding.java`:
  `@TransactionalEventListener(AFTER_COMMIT)` sobre `VersionPorRevisar`, en un ejecutor aparte o
  en línea según `revision-async`. El almacén y la IA van fuera de transacción. Recorre todos los
  `DetectorIncongruencias`, llama a la IA con `yaDetectados` y filtra por literal. Marca como
  `RESUELTO` lo abierto de versiones anteriores de la variante. El mapeo propuesto sale de
  `DetectorFechas.diaDeOpcion` (confianza 1.0) y, si no, de la IA; conserva lo confirmado cuyas
  etiquetas sigan en el HTML
- [x] T027 [US2] [BE] Endpoints: relanzar revisión (202) y descartar hallazgo (motivo de 5–500
  caracteres, auditoría `HALLAZGO_DESCARTADO`). El detalle calcula `DESACTUALIZADA` y el estado
  derivado (tabla de `data-model.md`)
- [x] T028 [US2] [BE] `T/campanas/RevisorLandingTest.java`: bloqueo, descarte con motivo, IA
  caída → `NO_DISPONIBLE`, huella cambiada → `DESACTUALIZADA`, fragmento de la IA inventado →
  fuera, aviso `OFRECE_OTROS_DIAS` que no bloquea
- [x] T029 [US2] [UI] `UI/features/campanas/hallazgos.ts`: fragmento → esperado → sugerencia
  (copiar), descartar con motivo obligatorio, estado derivado como chip, sondeo cada 3 s mientras
  está `EN_CURSO` y «Relanzar revisión»

## Phase 5: US3 — Aprobar y entregar el HTML final (P1)

**Independent Test**: quickstart §3.

- [x] T030 [US3] [BE] `PUT /variantes/{id}/mapeo` (día ajeno u opción que no está en la vigente →
  422; auditoría `VARIANTE_MAPEO_CONFIRMADO`)
- [x] T031 [US3] [BE] `J/campanas/aplicacion/Aprobacion.java`:
  - `aprobar(id, confirmoRevisionManual)` con los motivos 409 del contrato y la auditoría
    `VARIANTE_APROBADA` o `_SIN_IA`; devuelve `endpointRegistro`, `descarga` y
    `corsRecordatorio`;
  - `htmlFinal(id)` monta la versión **aprobada** en modo FINAL: `sesiones` desde el mapeo
    (etiqueta → fecha del día y slug del evento); sin selector, el día de la campaña; con
    consentimiento, `prefijoPais`, `apiBase` y `baseEntrada` (`renaser.correo.base-entrada`),
    `campana: {codigo de la variante, version}`. Nombre de archivo
    `<campaña>-<variante>-v<n>.html` en slug. Auditoría `VARIANTE_HTML_DESCARGADO`
- [x] T032 [US3] [BE] `T/campanas/AprobacionTest.java`: cada motivo de bloqueo; con el agente
  caído exige confirmación; dos descargas iguales byte a byte; v3 subida sin aprobar → la
  descarga sigue siendo la v2
- [x] T033 [US3] [UI] `UI/features/campanas/aprobar.ts`: tabla del mapeo (desplegable de días y
  confianza), motivos del 409 en lenguaje llano, casilla «Revisé las fechas a mano» solo si
  `NO_DISPONIBLE`, botón «Aprobar» y «Descargar HTML final», endpoint con botón copiar y el
  recordatorio de CORS
- [x] T034 [US3] [BE] Documentar en `docs/16-despliegue-ec2-cli.md`: bucket S3 (bloqueo de acceso
  público, SSE-S3), política del rol `s3:GetObject`/`s3:PutObject` sobre
  `arn:aws:s3:::<bucket>/campanas/*`, `RENASER_CAMPANAS_ALMACEN=s3`, `RENASER_CAMPANAS_S3_BUCKET`,
  `RENASER_CAMPANAS_API_BASE`, y `CORS_ORIGENES` al desplegar un HTML final. `deploy/env.ejemplo`
  y `deploy/compose.yaml` pasan las variables

## Phase 6: US4 — Atribución y ruta del bot por campaña (P2)

**Independent Test**: quickstart §4–§7.

### Atribución (carril BE)

- [x] T035 [US4] [BE] `J/api/dto/IntakeRequest.java` (`Origen` + `utm_campaign`, `utm_content`,
  `campana`, `campana_version`), `J/intake/SolicitudIntake.java` (campos opcionales `campana`,
  `campanaVersion`, `canal`), `J/api/IntakeController.java` (mapeo null-safe) y
  `J/intake/IntakeService.java` (en `alta` y `reingreso` llama a `AtribucionSink.atribuir` en la
  misma transacción; un código desconocido se ignora con WARN)
- [x] T036 [US4] [BE] `J/campanas/aplicacion/AtribucionCampanas.java` implementa
  `AtribucionSink`: resuelve el código de variante y, si no, el de campaña; marca `primera` y
  `desde_archivada`; comprueba el caso `variante_id` NULL; auditoría `CAMPANA_ATRIBUIDA`
- [x] T037 [US4] [BE] `T/intake/IntakeContratoCampanaTest.java`: el cuerpo de hoy sin campaña da
  201 igual; con código crea la atribución; con código inexistente da 201 sin atribución; dos
  variantes dejan un asistente, dos filas y `primera` en la primera; una variante archivada marca
  `desde_archivada`
- [x] T038 [US4] [BE] `J/campanas/aplicacion/EmbudoCampanas.java` + `GET /campanas/{id}/embudo`
  (registros por atribución, pidió entrada por auditoría de entrega, confirmados por estado,
  asistieron por check-in, y bot con `CAMPANA_ENTRADA` e inscritos por chat), y campaña, variante,
  versión y UTM en la ficha 360 (`J/api/ContactosService.java` + DTO)

### Bot (carril BOT)

- [x] T039 [US4] [BOT] `J/attendee/RespuestaDelBot.java` + `RespuestasDelBot.java`: columna
  `campana_id`; `deEvento`, `entradasDeEvento` y `generales` filtran `campana_id IS NULL`;
  nuevos `deCampana(id)` y `entradasDeCampana(id)`; `copiarDelEvento(campanaId)` crea borradores.
  Test de regresión: una respuesta de campaña nunca aparece en las consultas del evento
- [x] T040 [US4] [BOT] `J/api/BotAdminController.java`: `campanaId` opcional en `GET/POST
  /respuestas` (el backend fija `evento_id` = el evento de la campaña), y `PUT
  /campanas/{id}/ruta` (409 si no hay ninguna entrada activa) y `POST
  /campanas/{id}/ruta/copiar-del-evento`, con sus auditorías
- [x] T041 [US4] [BOT] `J/campanas/aplicacion/OrigenDelContactoDb.java` implementa
  `OrigenDelContacto` con `JdbcClient`, en el orden `CODIGO` → `ATRIBUCION` → `REGISTRO` (evento
  próximo) → `INTERESADO` con campaña → `RECORRIDO` de las últimas 24 h con campaña. Solo actúa
  con `renaser.campanas.bot=true`. Incluye test
- [x] T042 [US4] [BOT] `J/agentclient/application/EntradaPorCampana.java` + enganche en
  `PuenteAgente.alRecibirMensaje`, después de `InscripcionPorWhatsApp` y antes de `MenuDelBot`.
  Con código `(c:…)`:
  - interesado con campaña y variante (`Interesados` + columnas);
  - recorrido `CAMPANA_ENTRADA` con campaña y variante;
  - entradas de la ruta si `ruta_activa`; si no, la tarjeta del evento (`MenuDelBot.enviarTarjeta`).
- [x] T043 [US4] [BOT] `J/agentclient/application/MenuDelBot.java`, sin código y con
  `renaser.campanas.bot=true`:
  - `respuestaPara` busca primero en la ruta de la campaña de origen;
  - un saludo con campaña y ruta activa manda las entradas de la ruta;
  - un saludo sin ningún origen ni evento manda `PROXIMOS_EVENTOS` y anota `PROXIMOS_OFRECIDOS`.

  Con el interruptor apagado, nada de esto se consulta
- [x] T044 [US4] [BOT] `J/intake/InscripcionPorWhatsApp.java`: `atender` acepta un origen
  opcional (campaña, variante, día) que se guarda en `inscripcion_chat`; `inscribir` manda
  `dias=[día]` si lo hay y el `canal=WHATSAPP` con el código a `SolicitudIntake`, para que la
  atribución salga sola. `MenuDelBot.inscribir` pasa el origen cuando el botón viene de una ruta
  de campaña
- [x] T045 [US4] [BOT] `T/agentclient/ContratoTextoBotTest.java`: `(slug)` sigue igual, `(c:…)`
  entra en la campaña, ambos sufijos → gana el slug, mayúsculas, código desconocido → flujo
  normal. `T/agentclient/RutaDeCampanaIT.java`: persona atribuida → ruta de campaña; sin rastro →
  próximos eventos (sin eventos pasados); interruptor apagado → las mismas respuestas que antes
  (regresión); inscripción por chat desde la ruta → atribuida con `canal=WHATSAPP` y día de la
  campaña

### Consola (carril UI)

- [x] T046 [US4] [UI] Enlace de WhatsApp en campaña y variante (saludo editable +
  `(c:código)`, usando `UI/shared/whatsapp.ts`, con botones copiar y QR), el aviso «el evento no
  tiene inscripción por WhatsApp» y el embudo por campaña y variante
- [x] T047 [US4] [UI] Ruta del bot de la campaña: `UI/features/bot/` gana un selector
  «Evento | Campaña» que reutiliza el editor de respuestas y `flujos-evento.ts` con `campanaId`;
  en la campaña, «Copiar la ruta del evento» y el interruptor «Ruta activa»
- [x] T048 [US4] [UI] Ficha 360: bloque «Origen» con campaña, variante, versión, UTM y canal

## Phase 7: Polish (el orquestador, tras fusionar los carriles)

- [x] T049 Fusionar `contracts/campanas-api.yaml` en `contracts/openapi-crm.yaml`
- [x] T050 [P] `J/campanas/README.md` (dueños, puertos, cómo añadir un detector),
  `docs/20-plan-mejora-crm-y-landings.md` (sección Campañas) y `docs/bitacora.md` (agente
  `revisar_landing`)
- [x] T051 `./mvnw verify`, `npm --prefix crm-ui test -- --watch=false`,
  `npm --prefix crm-ui run build` y `uv run pytest -q` en verde
- [x] T052 Recorrer `quickstart.md` §1–§7 en local y anotar el resultado

## Dependencies & Execution Order

```
Fase 1 ✔ ─▶ Fase 2 (orquestador: T004–T009, commit)
              ├─▶ [BE]  T011–T015 → T024–T028 → T030–T032, T034 → T035–T038
              ├─▶ [BOT] T039 → T040 → T041 → T042 → T043 → T044 → T045
              └─▶ [UI]  T016–T020 → T029 → T033 → T046–T048
                         ▼
                 Fase 7 (orquestador: fusionar, T049–T052)
```

- Los carriles no comparten archivos. [BOT] usa `AtribucionSink` a través del puerto (foundational),
  no la implementación de [BE].
- [UI] programa contra `contracts/campanas-api.yaml` y no espera al backend.

## Parallel Example

```text
Tras T009 (commit de la base):
  agente BE  (worktree) → T011…T038 [BE]
  agente BOT (worktree) → T039…T045
  agente UI  (worktree) → T016…T020, T029, T033, T046…T048
```

## Implementation Strategy

1. **MVP = US1 + US2 + US3** (carriles BE y UI): marketing sube, revisa, aprueba y descarga el
   HTML final que registra en el CRM.
2. **US4**: atribución (BE) y ruta del bot (BOT), esta última detrás de
   `renaser.campanas.bot=false` hasta probarla con dos números del equipo.
3. No se despliega el día de un evento. V17 va después de `respaldo.sh`.
