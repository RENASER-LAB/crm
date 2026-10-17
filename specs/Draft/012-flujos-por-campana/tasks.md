---
description: "Tareas de la spec 012: flujos por campaña en el bot"
---

# Tasks: Flujos por campaña en el bot

**Input**: `specs/Draft/012-flujos-por-campana/` — [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts), [quickstart.md](quickstart.md)

**Tests**: cada tarea lleva sus pruebas y termina con su **Verifica**. La constitución exige MVN, NG y PY en verde.

**Organización**: por historia (US1–US7) y, aparte, por **frente** (F1–F5) con propiedad de archivos disjunta.
Cada tarea dice su frente entre llaves, p. ej. `{F2}`.

## Format: `[ID] [P?] [Story] {Frente} Descripción con ruta · Verifica`

Abreviaturas de rutas (desde la raíz del repo):
`J/` = `src/main/java/com/renaser/crm/renaser_crm/` · `JT/` = `src/test/java/com/renaser/crm/renaser_crm/` ·
`CS/` = `conversation-service/src/renaser_conversacion/` · `CST/` = `conversation-service/tests/` ·
`CE/` = `conversation-service/evals/` · `UI/` = `crm-ui/src/app/` · `S12/` = `specs/Draft/012-flujos-por-campana/`

Comandos de verificación:
- **MVN** = `./mvnw verify` (IT con Postgres en `TEST_CRM_JDBC_URL` → 15435; **nunca 5433/5434**)
- **NG** = `npm --prefix crm-ui test`
- **PY** = `(cd conversation-service && uv run pytest)`
- **ESC0** = los 112 escenarios con **motor falso** (no-regresión, sin costo)
- **ESCR** = suite `CE/escenarios-recorridos.json` con rúbrica, motor falso; con modelo **solo** bajo pedido del
  dueño y `--max 50`

Reglas para todos: commits `tipo(alcance): …` sin atribución (hay hook); sin push, PR ni producción; migraciones
solo aditivas; textos en español llano; reglas de interacción R13 de la spec 011; la IA nunca redacta texto de un
recorrido.

## Frentes en paralelo

Ningún archivo pertenece a dos frentes. Si un frente necesita algo de un archivo ajeno, lo **importa** (no lo
edita) o espera la tarea del dueño indicada en «Depende de».

| Frente | Qué hace | Archivos que le pertenecen (solo él los edita) | Arranca | Depende de |
|---|---|---|---|---|
| **F1 Motor de recorridos (bot)** | Migración 019, copia local de versiones desde el feed, elección de recorrido, pasos y botones, modo cerrado de la IA, estados duros desde el CRM, sobre `recorrido.cambio`, OpenAPI del bot | `conversation-service/migrations/019_recorridos.sql`, `CS/dominio/{recorridos,publicaciones,contratos}.py`, `CS/workers/{turnos,recorridos,atribuciones,main}.py`, `CS/agentes/coordinador.py`, `CS/api/{app,recorridos}.py`, `CST/unit/test_recorridos*.py`, `CST/integration/test_recorridos*.py`, `CST/contract/**`, `contracts/openapi-conversation.yaml` | **Ya** (T003, T005) | T002 para probar contra el feed real |
| **F2 Calendario de contacto (bot)** | Reglas por persona, horario, prioridad, motivo; API de configuración y decisiones | `CS/dominio/{calendario,politica,envios_crm}.py`, `CS/api/calendario.py`, `CST/unit/test_calendario.py`, `CST/unit/test_politica*.py`, `CST/integration/test_calendario*.py`, `CST/integration/test_envios*.py` | **Ya** (T006: funciones puras) | T003 (tablas) y T005 (campos de contrato y router) para T026–T028 |
| **F3 CRM: flujo, versiones, feed y proyección** | V38, plantillas, validación, publicar/volver, feed `RECORRIDO`, recepción de `recorrido.cambio`, `pago_confirmado` en registros, proxy del calendario, contratos del CRM | `src/main/resources/db/migration/V38__recorridos_campana.sql`, `src/main/resources/recorridos/**`, `J/recorridos/**` (nuevo), `J/api/{RecorridosAdminController,IntegracionConversacionController,BandejaController}.java`, `J/conversationclient/{PublicacionesConversacion,RecorridosConversacion,ConsultasConversacion,BandejaConversacion,BandejaFalsa}.java`, `J/scheduling/application/EnvioEjecutor.java`, `JT/recorridos/**`, `JT/api/{RecorridosAdminControllerIT,BandejaControllerIT}.java`, `JT/integracion/{PublicacionesConversacionIT,RecorridosConversacionIT,ConsultasConversacionIT}.java`, `contracts/openapi-crm.yaml`, `contracts/openapi-chatbot-integration.yaml`, `UI/core/api/**` (generado) | **Ya** (T002, T004) | — |
| **F4 Consola** | Sección «Conversación del bot» en la campaña, renglón en «Lista para publicar», ficha con recorridos y envíos suprimidos, tarjeta «Calendario de contacto» en Ajustes | `UI/features/campanas/conversacion-bot/**` (nuevo), `UI/features/campanas/{campanas-evento,lista-publicar,lenguaje-llano}.ts` (+ `.spec.ts`), `UI/features/contactos/**`, `UI/features/settings/**`, `UI/core/recorridos/**` (nuevo) | Tras T002 (modelos generados); antes, con `npm --prefix crm-ui run mock` | T002; T010–T012 para probar contra el CRM; T028 para Ajustes real |
| **F5 Evaluación y documentación** | Rúbrica de 10 criterios y vetos, suite de recorridos ≤ 50, opciones `--archivo --rubrica --max` del corredor, guía de operación y bitácora | `CE/**`, `conversation-service/tools/escenarios_whatsapp.py`, `CST/unit/test_rubrica.py`, `docs/recorridos-por-campana.md` (nuevo), `docs/bitacora.md` | **Ya** (T007) | F1 (T017) y F2 (T027) para correr ESCR completa |

Orden recomendado: **F3 (T002) y F1 (T003, T005) primero**, porque fijan contrato y esquema. F2 y F5 arrancan
desde el minuto cero con lógica pura y pruebas unitarias; F4 entra en cuanto exista T002 (o contra el mock).
Cierre: Phase 10 con todos los frentes.

---

## Phase 1: Setup

- [X] T001 {F5} Línea base en la rama: correr MVN, NG, PY y ESC0 y anotar el resultado al pie de `S12/quickstart.md` (sección «Línea base», la crea F5 con permiso puntual de este archivo de la spec) · Verifica: los cuatro comandos corren y su resultado queda anotado

---

## Phase 2: Foundational (bloquea a todas las historias)

- [X] T002 {F3} Contrato primero: copiar a `contracts/openapi-crm.yaml` las rutas de `S12/contracts/recorridos-crm.yaml` (admin de recorrido, ficha, proxy `/api/bandeja/calendario*`) y a `contracts/openapi-chatbot-integration.yaml` el tipo `RECORRIDO` del feed, `POST /recorridos` y el campo opcional `pago_confirmado` de registros; regenerar `UI/core/api/` con `npm --prefix crm-ui run api:gen` · Verifica: `npm --prefix crm-ui run build`, NG
- [X] T003 [P] {F1} Migración `conversation-service/migrations/019_recorridos.sql` según [data-model.md](data-model.md): `recorrido_version` (PK `(campana_id, version)`, trigger que impide cambiar `definicion`), `recorrido` (único parcial abierto por conversación, único `(conversacion_id, campana_id)`, checks de estado y motivo), `recorrido_evento`, `calendario_contacto` (defaults 08:00–20:00 Lima, 1/día, 3/semana, 3/día transaccional), `calendario_decision`; prueba de migración en `CST/integration/test_recorridos_migracion.py` (unicidades y trigger) · Verifica: PY
- [X] T004 [P] {F3} Migración `src/main/resources/db/migration/V38__recorridos_campana.sql` según data-model: `crm.recorrido_flujo`, `crm.recorrido_version` (trigger de inmutabilidad), `crm.recorrido_auditoria` (solo inserción), `crm.recorrido_persona` (dedupe por `ultimo_evento_id`) · Verifica: MVN (Flyway valida en los IT)
- [X] T005 {F1} Contratos del bot: en `CS/dominio/contratos.py` el tipo de publicación `RECORRIDO`, la definición (modelo Pydantic equivalente a `S12/contracts/recorrido-definicion.schema.json`), `SolicitudEnvio.campaign_id/event_id` y `ResultadoEnvio.retry_after` opcionales, `CalendarioContacto`, `DecisionCalendario`, `SobreRecorridoCambio`; registrar en `CS/api/app.py` los routers `CS/api/recorridos.py` y `CS/api/calendario.py` (este último lo crea vacío F1 y lo llena F2: excepción de propiedad pactada, F1 solo crea el archivo con `router = APIRouter(prefix="/v1")`); regenerar `contracts/openapi-conversation.yaml` con `conversation-service/tools/exportar_openapi.py` · Verifica: `uv run pytest tests/contract/test_openapi.py`, PY
- [X] T006 [P] {F2} Lógica pura del calendario en `CS/dominio/calendario.py`: `clase(origen)` (AGENDA/INSCRIPCION → TRANSACCIONAL, CAMPANA → COMERCIAL, RESPUESTA/MANUAL → no proactivo), `decidir(config, conteos, ahora, clase, transaccional_pendiente)` → `PERMITIDO|REPROGRAMADO(retry_after)|SUPRIMIDO(motivo)` con orden baja → horario → tope transaccional → tope comercial (reserva 1 cupo si hay transaccional pendiente) y cambio de día/semana en la zona configurada; pruebas en `CST/unit/test_calendario.py` (bordes 07:59/08:00/19:59/20:00, cambio de semana, reserva) · Verifica: PY
- [X] T007 [P] {F5} Rúbrica en `CE/rubrica.py`: 10 criterios 0–2 y 4 vetos; vetos, «estado CRM» y «permisos» deterministas (comparan con `facts` publicados, hechos CRM del escenario y BAJA); los 7 criterios de calidad vía juez opcional (interfaz `Juez` con `JuezFalso` por defecto); pruebas en `CST/unit/test_rubrica.py` (cupo inventado → veto; respuesta amable que no contesta → 0 en respuesta directa) · Verifica: PY

**Checkpoint**: contratos, esquemas y lógica pura listos; las historias avanzan en paralelo.

---

## Phase 3: User Story 1 - El bot sigue el flujo de la campaña (Priority: P1) 🎯 MVP

**Goal**: con un código de campaña que tiene versión publicada, el bot recorre los pasos aprobados; sin flujo, nada cambia.

**Independent Test**: quickstart Q2, Q3, Q11 con una versión cargada a mano en la base de ensayo del bot (15434).

### CRM (F3)

- [X] T008 [P] [US1] {F3} Feed: `J/conversationclient/PublicacionesConversacion.java` publica `type=RECORRIDO` (`source_id=recorrido:<campana_id>`, `revision`=número, `facts` con definición y huella) solo para campañas `ACTIVA` con `version_vigente_id`; tombstone al retirar o archivar; prueba en `JT/integracion/PublicacionesConversacionIT.java` · Verifica: MVN

### Bot (F1)

- [X] T009 [P] [US1] {F1} `CS/dominio/publicaciones.py`: al aplicar `RECORRIDO` guardar la versión en `recorrido_version` (idempotente por `(campana_id, version)`, verifica huella), marcar `vigente`; tombstone → ninguna vigente para esa campaña sin borrar versiones con recorridos abiertos; pruebas en `CST/integration/test_recorridos_feed.py` · Verifica: PY
- [X] T013 [US1] {F1} Motor en `CS/dominio/recorridos.py`: `abrir_o_retomar(conversacion, codigo)`, `paso_actual`, `render(paso, facts)` (marcadores de la lista cerrada; si falta un dato, no envía y deriva), `aplicar_opcion(id_boton)` con ids `paso:<campana>:<version>:<paso>:<opcion>`, acciones `IR_A_PASO|DATO_EVENTO|ENLACE_PAGO|UNIRSE_GRUPO|DERIVAR|TERMINAR` y delegación de `INSCRIBIR`/`REENVIAR_QR` a `HerramientasNegocio` (importa `CS/dominio/operaciones.py`, no lo edita); pausa con toma humana; BAJA cierra; pruebas `CST/unit/test_recorridos.py` · Verifica: PY
- [X] T014 [US1] {F1} Modo cerrado en `CS/agentes/coordinador.py`: `elegir_opcion(texto, opciones) -> id | NINGUNA` en `MotorPydantic` (salida estructurada, sin texto) y `MotorFake` (coincidencia de palabras, determinista); fallo o tiempo → `NINGUNA`; pruebas `CST/unit/test_recorridos_ia.py` · Verifica: PY
- [X] T015 [US1] {F1} Cadena de turnos en `CS/workers/turnos.py`: el motor de recorridos va después de medios y postulantes EX y **antes** de captación y menú; sin recorrido aplicable deja pasar; `NINGUNA` → respuesta general actual y el paso queda igual; texto ambiguo → repetir el paso con sus botones; pruebas `CST/integration/test_recorridos_turnos.py` (Q2, Q3, Q11) · Verifica: PY y ESC0 (112 sin cambios)
- [X] T016 [US1] {F1} Sobre `recorrido.cambio`: cada fila de `recorrido_evento` se entrega por `CS/workers/atribuciones.py` (misma integración ordenada que `atribucion.campana`) a `POST /api/integraciones/conversacion/v1/recorridos`; prueba en `CST/integration/test_recorridos_sobre.py` · Verifica: PY
- [X] T017 [US1] {F1} Regenerar `contracts/openapi-conversation.yaml` tras T013–T016 · Verifica: contrato y PY

**Checkpoint**: MVP del bot con versiones sembradas; listo para conectar con la consola.

---

## Phase 4: User Story 2 - Sin cruce de datos entre campañas (Priority: P1)

**Goal**: un recorrido abierto por conversación, cambio y retorno sin duplicar, «¿Sobre cuál evento?».

**Independent Test**: quickstart Q4 y Q5.

- [X] T018 [US2] {F1} En `CS/dominio/recorridos.py`: cambio de campaña cierra con `CAMBIO_DE_CAMPANA` y abre/retoma la otra en una sola transacción (bloqueo por conversación); retorno a la misma campaña reabre en su paso; `datos` por recorrido; inscripción con el código de la campaña del recorrido; dos códigos casi simultáneos → gana el último; pruebas `CST/integration/test_recorridos_cruce.py` (≥ 10 casos de cambio y retorno, SC-003) · Verifica: PY
- [X] T019 [US2] {F1} Sin código: candidatas (recorridos previos de la persona primero, luego campañas vigentes de la cuenta), `elegir_campana(texto, candidatas)` en modo cerrado (T014), «¿Sobre cuál evento?» como texto fijo aprobado con botones `rec:<campana_id>` (≤ 3) o lista (≤ 10 por fecha + «Otro evento» → derivar), distinguiendo ciudad y fecha; botón viejo de otra campaña = cambio; pruebas `CST/integration/test_recorridos_eleccion.py` · Verifica: PY y ESC0

---

## Phase 5: User Story 3 - Armar y publicar desde la consola (Priority: P1)

**Goal**: plantilla → borrador → validación → «Aprobar y publicar», en pantallas existentes.

**Independent Test**: quickstart Q1 (≤ 10 min, sin ayuda).

### CRM (F3)

- [X] T010 [P] [US3] {F3} Plantillas `src/main/resources/recorridos/gratuito.json` y `pagado.json` (pasos de research R10, textos de ejemplo en llano con marcadores) y `J/recorridos/PlantillasRecorrido.java`; prueba que ambas validan contra el esquema · Verifica: MVN
- [X] T011 [US3] {F3} `J/recorridos/ValidadorRecorrido.java`: esquema + reglas del `$comment` (botones ≤ 3/≤ 20, alcanzabilidad, `IR_A_PASO` existente, marcadores cerrados, `ENLACE_PAGO` solo en pagado, pasos `alcanza_por_hecho` no son destino, recordatorio fuera de ventana con plantilla aprobada) y veracidad (cifras, fechas y montos escritos a mano que no coinciden con la campaña → falta con el dato correcto y sugerencia de marcador); mensajes en llano por paso; pruebas `JT/recorridos/ValidadorRecorridoTest.java` · Verifica: MVN
- [X] T012 [US3] {F3} `J/recorridos/RecorridosCampana.java` + `J/api/RecorridosAdminController.java`: crear desde plantilla, guardar borrador (bloqueo optimista), validación, publicar (versión inmutable, huella, actor, motivo, auditoría; idempotente por `Idempotency-Key`); «Aprobar y publicar» de la campaña (spec 011) publica también el borrador válido; prueba `JT/api/RecorridosAdminControllerIT.java` · Verifica: MVN

### Consola (F4)

- [X] T020 [P] [US3] {F4} Cliente `UI/core/recorridos/recorridos-api.ts` sobre los modelos generados (+ spec) · Verifica: NG
- [X] T021 [US3] {F4} Componente `UI/features/campanas/conversacion-bot/conversacion-bot.ts` montado en `campanas-evento.ts`: estado vacío en llano con «Empezar con la plantilla de evento gratuito/de pago» (sugerida por `acceso`), lista vertical de pasos (mensaje con contador, «Insertar fecha/lugar/precio…», botones con «¿Qué hace?» en llano), avisos por paso, «Ver como en WhatsApp», guardado con «Guardando…/Guardado»; reglas R13 (sin animación en lo frecuente, `:active` 0.97, objetivos ≥ 40 px); pruebas `conversacion-bot.spec.ts` y casos nuevos en `lenguaje-llano.spec.ts` (sin «recorrido», «nodo», «versión vigente» en pantalla: se dice «la que usa el bot») · Verifica: NG y `npm --prefix crm-ui run build`
- [X] T022 [US3] {F4} Renglón «Conversación del bot: lista / falta …» en `UI/features/campanas/lista-publicar.ts` (lee `/validacion`; sin conversación propia = «El bot responde como siempre», no bloquea) · Verifica: NG

---

## Phase 6: User Story 4 - Versiones y volver a la anterior (Priority: P2)

**Independent Test**: quickstart Q7.

- [X] T023 [US4] {F3} `PUT /recorrido/vigente` (volver a versión anterior, solo puntero, motivo obligatorio) y `DELETE` (quitar conversación propia); auditoría; feed reemite la versión elegida como `revision` vigente; pruebas en `JT/api/RecorridosAdminControllerIT.java` · Verifica: MVN
- [X] T024 [US4] {F1} Versión fija por recorrido: los abiertos siguen con su `version` aunque cambie la vigente; campaña retirada → cierre `CAMPANA_RETIRADA` en el siguiente mensaje con texto fijo aprobado; prueba `CST/integration/test_recorridos_versiones.py` · Verifica: PY
- [X] T025 [US4] {F4} En `conversacion-bot.ts`: «Publicar cambios», historial corto («Versión 3 · 15 oct · Ana · motivo»), «Volver a la versión anterior» con confirmación en línea y motivo · Verifica: NG

---

## Phase 7: User Story 5 - Estados claros del recorrido (Priority: P2)

**Independent Test**: quickstart Q6 y Q3.

- [X] T029 [P] [US5] {F3} `pago_confirmado` en registros: `J/conversationclient/ConsultasConversacion.java` lo calcula desde `compra_hotmart` (`APROBADA` → true, `ANULADA` → false; importa de `J/pagos/`, no lo edita); prueba `JT/integracion/ConsultasConversacionIT.java` · Verifica: MVN
- [X] T030 [US5] {F1} Worker `CS/workers/recorridos.py` (registrado en `CS/workers/main.py`): para recorridos abiertos, consulta `/registros` y `/asistencias` por conversación y evento; fija `INSCRIPCION`, `CONFIRMACION`, `PAGO_CONFIRMADO`, `CHECKIN` solo con hecho (y `ANULADA` → `CHECKOUT`); solo avanza; `CHECKIN` cancela `recordatorio_en`; avanza al paso con `alcanza_por_hecho`; `UNIRSE_GRUPO` y clic de pago no cambian estado duro; sin CRM, reintenta sin perder; pruebas `CST/integration/test_recorridos_hechos.py` · Verifica: PY
- [X] T031 [US5] {F3} Proyección: `J/conversationclient/RecorridosConversacion.java` + `POST /recorridos` en `J/api/IntegracionConversacionController.java` (scope `crm:capture`, dedupe por `event_id`) → `crm.recorrido_persona`; `GET /api/contactos/{id}/recorridos` y conteo por estado en `GET /recorrido`; prueba `JT/integracion/RecorridosConversacionIT.java` · Verifica: MVN
- [X] T032 [US5] {F4} Ficha (`UI/features/contactos/contacto-ficha.ts`): «Conversaciones por campaña» con estado en llano («Pagó · confirmado por Hotmart», «Hizo clic en pagar, sin pago aún»), abierto/cerrado y motivo; conteo por estado en `conversacion-bot.ts` · Verifica: NG

---

## Phase 8: User Story 6 - Calendario de contacto por persona (Priority: P2)

**Independent Test**: quickstart Q8 y Q9.

- [X] T026 [US6] {F2} `CS/dominio/politica.py`: tras baja y antes de las reglas existentes, aplicar `calendario.decidir` a envíos proactivos (conteo por `interlocutor` en `calendario_decision` del día y semana locales); `RECHAZADO` con `calendario_*` y `retry_after`; registrar cada decisión; pruebas `CST/unit/test_politica_calendario.py` · Verifica: PY
- [X] T027 [US6] {F2} `CS/dominio/envios_crm.py`: pasar `campaign_id/event_id` a la decisión y devolver `retry_after`; los recordatorios del motor de recorridos (F1) usan la misma política (F1 importa, no edita); pruebas `CST/integration/test_envios_calendario.py` (3 campañas, tope 1/día, transaccional primero, 21:30 → 08:00) · Verifica: PY
- [X] T028 [US6] {F2} `CS/api/calendario.py`: `GET/PUT /v1/calendario` (scope nuevo `policy:write` para escribir, revisión esperada, Idempotency-Key) y `GET /v1/calendario/decisiones`; pruebas `CST/integration/test_calendario_api.py` · Verifica: PY (F1 regenera OpenAPI en T040)
- [X] T033 [US6] {F3} Proxy: `/api/bandeja/calendario` (GET/PUT) y `/api/bandeja/calendario/decisiones?contacto=` en la lista cerrada de `J/api/BandejaController.java`, con `BandejaConversacion`/`BandejaFalsa`; reprogramación del CRM: en el ejecutor de envíos, `calendario_*` con `retry_after` → reprograma; vencido → `SUPRIMIDO` con ese motivo (en `J/scheduling/application/EnvioEjecutor.java`, solo donde lee el resultado del bot); credencial de servicio gana `policy:write` en `deploy/` (anotar para F5); prueba `JT/api/BandejaControllerIT.java` · Verifica: MVN
- [X] T034 [US6] {F4} Tarjeta «Calendario de contacto» en `UI/features/settings/` (horario, «máximo de invitaciones por persona al día/semana», «máximo de avisos del evento al día», explicación en llano) y en la ficha «Mensajes que no se enviaron» con motivo en llano · Verifica: NG

---

## Phase 9: User Story 7 - Rúbrica de 10 criterios (Priority: P3)

**Independent Test**: ESCR con motor falso; con modelo, ≤ 50.

- [X] T035 [P] [US7] {F5} Suite `CE/escenarios-recorridos.json` (≈ 30): cruce y retorno, sin código con 2–4 campañas, texto que nombra el evento, botón viejo, pago sin cobro, grupo sin inscripción, check-in cancela recordatorios, BAJA a mitad, toma humana, versión en curso, calendario (tope, horario, prioridad), CRM caído; cada uno con `estado_crm_esperado` y vetos aplicables · Verifica: valida contra el esquema del archivo
- [X] T036 [US7] {F5} `conversation-service/tools/escenarios_whatsapp.py`: `--archivo`, `--rubrica` (reporte por criterio, vetos y total), `--max` (por defecto 50; más exige `--confirmo-costo`), juez DeepSeek solo con `--real`; los 112 siguen corriendo igual sin flags · Verifica: ESC0 y ESCR con motor falso (**no** correr con modelo)

---

## Phase 10: Polish & Cross-Cutting

- [X] T040 {F1} OpenAPI final del bot tras T024, T028, T030 · Verifica: `tests/contract/test_openapi.py`
- [X] T041 {F3} OpenAPI final del CRM y cliente generado tras T023, T031, T033 · Verifica: MVN, NG
- [X] T042 {F5} `docs/recorridos-por-campana.md` (cómo armar y publicar, cómo volver atrás, calendario, cómo leer la rúbrica) y entrada en `docs/bitacora.md` · Verifica: revisión del dueño
- [X] T043 Todos: quickstart Q1–Q12 en local (bases 15434/15435) y SC-001…SC-007; ESCR con modelo **solo** si el dueño lo autoriza (≤ 50) · Verifica: tabla de resultados en `docs/bitacora.md`

---

## Dependencies & Execution Order

- Foundational: T002 → T020, T021…; T003 → T009, T013, T026; T005 → T026–T028 y todo lo del bot que use contratos; T004 → T008, T010–T012.
- US1 (bot) necesita T003, T005, T009; para probar de punta a punta, T008 y T012.
- US2 depende de T013 y T014. US4 depende de T012 (CRM) y T013 (bot). US5: T030 depende de T029 para pagados.
- US6: T026 depende de T006 y T003; T033 de T028. US7: T036 depende de T007; ESCR completa, de T019 y T027.
- Numeración no contigua a propósito: los ids se agruparon por historia, no por orden de ejecución.

## Implementation Strategy

1. MVP = Phase 2 + US1 + US2 + US3 (P1): campañas con flujo publicado desde la consola y sin cruce. Probar Q1–Q5, Q11.
2. Luego US4 y US5 (seguridad de cambios y estados veraces), US6 (calendario) y US7 (rúbrica).
3. Un agente por frente (F1–F5) con la tabla de [Frentes en paralelo](#frentes-en-paralelo); cada uno solo edita sus archivos, corre la verificación de cada tarea y hace commit al terminarla.

## Notes

- `[P]` = otro archivo y sin dependencias pendientes. `{Fn}` = frente dueño de los archivos.
- Excepciones de propiedad pactadas: `CS/api/calendario.py` lo crea F1 vacío en T005 y desde ahí es de F2; `S12/quickstart.md` lo toca F5 solo para la línea base (T001); `deploy/` (scope `policy:write` de T033) no es de ningún frente: va como nota para el despliegue.
- No se crea ninguna pantalla ni ruta nueva: el componente nuevo se monta en `campanas-evento.ts`.
- Fuera de alcance: ManyChat y otros canales, editor de nodos libres, multimarca, A/B de flujos, tipos de recorrido programa/consultoría/comunidad.
- Riesgos: (1) la IA eligiendo mal entre opciones → `NINGUNA` ante duda y botones siempre visibles; (2) el calendario puede frenar recordatorios legítimos si los topes son bajos → transaccional con tope propio y reserva; (3) ids de botón ≤ 256 caracteres (Meta); (4) cambios en la cadena de `turnos.py` pueden romper los 112 → ESC0 en cada tarea de F1; (5) `EnvioEjecutor.java` es del CRM (Andy) → T033 toca solo la lectura del resultado; (6) costo del juez → `--max 50` y `--confirmo-costo`.
