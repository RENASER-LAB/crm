# Tareas: exportar a Excel los números que le escribieron al bot (spec 024)

**Entrada:** `plan.md`, `research.md`, `data-model.md`, `contracts/`, `quickstart.md`.
**Rama:** `024-exportar-contactos-bot`. Las tareas marcadas [P] pueden ir en paralelo (archivos distintos).
**Regla:** un commit por pieza terminada; nada de postulantes; puertos de tests 15434 (bot) y 15435 (CRM) o H2.

## Fase 1: preparación

- [ ] T001 Agregar `org.dhatim:fastexcel` 0.19.0 a `pom.xml`.

## Fase 2: bot, nombre de perfil de WhatsApp (AC-08)

- [ ] T002 [P] `dominio/modelos.py`: `Entrada.nombre_perfil: str | None = None`, con un máximo de 80 caracteres.
- [ ] T003 `api/webhook.py::interpretar`:
  - mapear `value.contacts[]` (`wa_id` → `profile.name`) y limpiar el nombre con `nombre_publico`;
  - un `contacts` mal formado deja el nombre en `None` y no rompe el ingreso.
- [ ] T004 `infraestructura/postgres.py`: al ingresar, guardar `evidencia.nombre` solo si cambió, reutilizando la regla de
  `dominio/redes.py::guardar_nombre`.
- [ ] T005 Tests:
  - unitarios de `interpretar`;
  - de integración: guarda, reemplaza, descarta un correo, no rompe con `contacts` inválido.

## Fase 3: bot, `GET /v1/contactos` (AC-01, AC-05)

- [ ] T006 `dominio/contactos.py`:
  - consulta agrupada por número, solo WhatsApp, cuentas del operador en el ámbito de `account_id`;
  - `NOT c.postulante` siempre y al menos un `ENTRANTE`;
  - `nombre_perfil`, `nombre_chat` (observación `nombre` más reciente) y `ultima_vez`;
  - orden por `ultima_vez` desc y `telefono`, con cursor opaco.
- [ ] T007 `api/contactos.py` con el scope `chat:read`, registrado en la app.
- [ ] T008 Tests de integración:
  - dedupe por número entre dos cuentas;
  - postulante e Instagram fuera;
  - importados cuentan;
  - paginación con `limit=2`;
  - 403 sin scope.
- [ ] T009 Copiar el contrato a `contracts/openapi-conversation.yaml`.

## Fase 4: CRM (AC-01 a AC-07, AC-10)

- [ ] T010 [P] `conversationclient/BandejaConversacion`:
  - `contactos(cursor)` en la implementación HTTP;
  - el falso del perfil `dev`.
- [ ] T011 [P] `conversaciones/exportar/ContactosDelEvento`:
  - teléfonos y nombres de `asistente`, `conversacion_atribucion` (`APLICADO`) y `recorrido_persona` ⨝ `campana`;
  - SQL apto para H2.
- [ ] T012 [P] `conversaciones/exportar/ExcelContactos`:
  - hoja «Contactos», encabezados Número y Nombre, celdas de texto;
  - apóstrofo delante de `= + - @`.
- [ ] T013 `conversaciones/exportar/ExportadorContactos`:
  - recorre todas las páginas, cruza con el evento y aplica la prioridad de nombre;
  - deja la auditoría `EXPORTAR_CONTACTOS_BOT` sin datos personales.
- [ ] T014 `api/ExportarContactosController`: `GET /api/bandeja/contactos/excel?eventoId`, con:
  - 200 y nombre de archivo con slug y fecha de Lima;
  - 204, 404, 502 y 503.
- [ ] T015 Tests: unitarios del Excel y del cruce, e IT del endpoint con el bot falso que lee el `.xlsx`. Evento de pago y
  gratuito, en H2.
- [ ] T016 Copiar el contrato a `contracts/openapi-crm.yaml`.

## Fase 5: consola (AC-06, AC-09)

- [ ] T017 [P] `core/conversaciones/bandeja-api.ts`: `exportarContactos(eventoId?)` devuelve un archivo o nada si la
  respuesta es 204.
- [ ] T018 `features/conversations/exportar-contactos.ts`:
  - panel con «Todos los chats» y los eventos por fecha, y el botón «Descargar»;
  - avisos de lista vacía y de error;
  - adaptado a celular.
- [ ] T019 Botón «Exportar a Excel» en `conversation-list.ts`.
- [ ] T020 `ng test` del panel y de la API.

## Fase 6: E2E y cierre

- [ ] T021 E2E HTTP bot↔CRM: webhooks firmados con perfil → exportar global, E1 de pago y E2 gratuito; comparar con
  `quickstart.md`.
- [ ] T022 Playwright headless: botón → panel → descarga, a 1280 × 800 y a 390 × 844.
- [ ] T023 Carga: 5000 personas exportadas en menos de 10 s.
- [ ] T024 Suites completas: `uv run pytest`, `./mvnw verify` (H2) y `ng test`. Ruff y lint en verde.
