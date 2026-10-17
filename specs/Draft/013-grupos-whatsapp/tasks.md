---
description: "Tareas de la spec 013: grupos de WhatsApp por zona, campaña y evento"
---

# Tasks: Grupos de WhatsApp por zona, campaña y evento

**Input**: `specs/Draft/013-grupos-whatsapp/` — [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/grupos.md](contracts/grupos.md), [quickstart.md](quickstart.md)

**Tests**: cada tarea termina con su **Verifica**. La constitución exige MVN, NG y PY en verde.

Abreviaturas: `J/` = `src/main/java/com/renaser/crm/renaser_crm/` · `JT/` = `src/test/java/com/renaser/crm/renaser_crm/` ·
`CS/` = `conversation-service/src/renaser_conversacion/` · `CST/` = `conversation-service/tests/` ·
`UI/` = `crm-ui/src/app/` · `S13/` = `specs/Draft/013-grupos-whatsapp/`

Comandos: **MVN** = `./mvnw clean verify` (IT con Postgres `TEST_CRM_JDBC_URL` → 15435, con
`-Dspring.test.context.cache.maxSize=4 -Dspring.datasource.hikari.maximum-pool-size=4`, antes
`DROP SCHEMA IF EXISTS crm CASCADE`) · **NG** = `npm --prefix crm-ui test -- --watch=false` y `build` ·
**PY** = `(cd conversation-service && uv run pytest)` (15434) y `uv run ruff check` · **ESC0** = los 112 escenarios con
motor falso · **ESCG** = escenarios de grupos con motor falso. Todo lo que use base o puertos va bajo
`flock …/scratchpad/locks/bases-y-puertos.lock`. NUNCA 5433/5434.

Reglas: commits `tipo(alcance): …` sin atribución; sin push, PR ni producción; migraciones solo aditivas;
español llano; R13 de la spec 011; la IA nunca elige ni redacta el enlace.

## Phase 1: Contratos y migraciones

- [X] T001 Contrato del CRM: `GrupoWhatsapp`, `GrupoNuevo`, `GrupoCambio`, `AsignacionGrupo`, rutas de grupos y
  asignaciones, pieza `grupo` y acción `ELEGIR_GRUPO` de `Preparacion` en `contracts/openapi-crm.yaml`; cliente
  regenerado (`npm --prefix crm-ui run api:gen`) · Verifica: NG compila y el contrato valida
- [X] T002 [P] Contrato de integración: tipo `GRUPOS` y hechos `grupo_whatsapp_id`/`grupo_origen` de `CAMPANA` en
  `contracts/openapi-chatbot-integration.yaml` · Verifica: `CST/contract/test_openapi.py`
- [X] T003 [P] Migración CRM `src/main/resources/db/migration/V39__grupos_whatsapp.sql` · Verifica: MVN arranca
  sobre H2 y Postgres
- [X] T004 [P] Migración del bot `conversation-service/migrations/020_grupos_whatsapp.sql` · Verifica: PY migra

## Phase 2: CRM (US1, US2)

- [X] T005 [US1] `J/grupos/Enlace.java` y `Ciudades.java` (normalizar, validar) · Verifica: `JT/grupos/EnlaceTest`
- [X] T006 [US1] `J/grupos/{GrupoWhatsapp,GruposRepository,GestionGrupos}.java` con idempotencia, revisión,
  unicidad de ciudades, desactivar/borrar y auditoría (`Acciones.GRUPO_*`) · Verifica: `JT/grupos/GruposAdminIT`
- [X] T007 [US1] `GruposAdminController` y `ManejadorGrupos` (422/409) · Verifica: `GruposAdminIT`
- [X] T008 [US2] `AsignacionesAdminController` (campaña y evento): GET/PUT con efectivo y auditoría · Verifica:
  `JT/grupos/AsignacionGrupoIT`
- [X] T009 [US2] Feed: catálogo `grupos:catalogo` y grupo efectivo en `CAMPANA` en `PublicacionesConversacion` ·
  Verifica: `JT/conversationclient/PublicacionGruposIT`
- [X] T010 [US2] `Preparacion`: pieza informativa `grupo` · Verifica: pruebas de `Preparacion` actualizadas
- [X] T011 Semilla `dev`: Arequipa, Cusco y Fuera del Perú (enlaces reales) · Verifica: arranque con perfil `dev`

## Phase 3: Consola (US1, US2)

- [X] T012 [US1] `UI/core/grupos/grupos-api.ts` (cliente, errores, reglas) · Verifica: `grupos-api.spec.ts`
- [X] T013 [US1] `UI/features/settings/grupos-whatsapp.ts` y su montaje en Ajustes · Verifica: `grupos-whatsapp.spec.ts`
- [X] T014 [US2] `UI/features/campanas/selector-grupo.ts` con «+ Nuevo grupo»; montado en el alta/edición de la
  campaña y en `evento-editor.ts` · Verifica: specs de ambos
- [X] T015 [US2] Renglón «Grupo de WhatsApp» en `lista-publicar.ts` · Verifica: `lista-publicar.spec.ts`

## Phase 4: Bot (US3, US4)

- [X] T016 [US3] `CS/dominio/grupos.py`: normalizar, catálogo del feed, `elegir()` con las reglas, países,
  mudanza, preguntas y textos fijos · Verifica: `CST/unit/test_grupos.py`
- [X] T017 [US3] Ciudad recordada (`turno["ciudad_conocida"]`) y efecto de grupo en `Cola.completar` (envío y
  elección) · Verifica: `CST/integration/test_grupos_efectos.py`
- [X] T018 [US3] Captación usa el selector (ciudad → grupo) y no reenvía el mismo enlace · Verifica:
  `test_captacion*.py` actualizados
- [X] T019 [US3] `UNIRSE_GRUPO` de los recorridos usa el selector; pregunta la ciudad si falta · Verifica:
  `test_recorridos_*` actualizados
- [X] T020 [US3] «Quiero unirme al grupo», «reenvíame el enlace», bienvenida de campaña con grupo y respuesta
  a las preguntas (`grupos.responder_pregunta`, `grupos.atender`) en `CS/workers/turnos.py` · Verifica:
  `CST/integration/test_grupos_turnos.py`
- [X] T021 [US4] Mudanza y campaña de otra ciudad con elección por campaña · Verifica: `test_grupos_turnos.py`

## Phase 5: Escenarios y pruebas de punta a punta

- [X] T022 `conversation-service/evals/escenarios-grupos.json` con motor falso: campaña con grupo Arequipa;
  captación Instagram + Cusco → Cusco; Tacna sin grupo → general (o campaña); Chile → fuera del Perú; Cusco que
  entra por campaña de Arequipa; ciudad conocida no pregunta; ciudad desconocida pregunta y manda; mudanza
  Arequipa→Cusco; Arequipa en campaña de Cusco elige Cusco y luego Arequipa en otra campaña; no reenviar ·
  Verifica: ESCG
- [X] T023 No-regresión: ESC0 (112) y la suite de recorridos con motor falso · Verifica: igual que antes
- [X] T024 Playwright `e2e/playwright/tests/grupos.spec.ts`: crear Arequipa, Cusco, Fuera del Perú y Tacna,
  asignar Arequipa a una campaña, mandar por el webhook firmado el mensaje con `(c:código)` y verificar el enlace;
  capturas en el scratchpad · Verifica: corrida local
- [X] T025 Una corrida con DeepSeek real de ≤ 10 escenarios de grupos (única) · Verifica: bitácora

## Phase 6: Cierre

- [X] T026 `S13/quickstart.md`: prueba piloto en producción con el número del dueño
- [X] T027 Documentos: `docs/bitacora.md`/guía del bot si corresponde, `README` de módulos
- [X] T028 MVN + NG + PY + ruff + ESC0 finales; marcar tareas

## Dependencias

T001–T004 primero. T005→T006→T007→T008→T009→T010. T012→T013/T014→T015 (necesitan T001). T016 antes de
T017–T021. T022 después de T016–T021. T024 después de T007, T008, T013 y T020.
