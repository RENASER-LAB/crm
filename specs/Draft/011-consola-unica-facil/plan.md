# Implementation Plan: Consola única y fácil de usar

**Branch**: `integracion/local` (feature dir `011-consola-unica-facil`) | **Date**: 2026-10-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/011-consola-unica-facil/spec.md`

## Summary

Dos cambios con un mismo objetivo: que una persona de unos 40 años trabaje en **una sola consola**, la azul.

1. **Bandeja integrada (US1)**: la pantalla «Conversaciones» de la consola deja de leer el chat del bot antiguo y
   pasa a atender al bot nuevo a través de un **proxy del CRM** (`/api/bandeja/**`) que llama al servicio de
   conversación con una **credencial de servicio** en nombre del operador fijo «Consola del equipo». El bot no
   cambia su autenticación; solo gana `GET /v1/plantillas`, la autorización de plantilla al tomar fuera de la
   ventana y un filtro de seguimientos. Lo que solo tenía la bandeja aparte se agrega a pantallas azules que ya
   existen: seguimiento en la ficha, «Lo que el bot sabe en general» en Ajustes, métricas en KPIs. De 34 funciones
   de la bandeja aparte, 13 se reutilizan, 17 se agregan y 4 no hacen falta ([research R1](research.md)). Después
   se retiran `conversation-ui/` y el puerto 8443, y se enmienda el principio VIII (3.0.0).
2. **Alta fácil (US2–US5)**: en la ruta existente `/eventos/nuevo`, un formulario crea evento + campaña + primera
   landing en un paso (`POST /api/admin/altas`, idempotente); los datos viven una vez en su nivel (V37); los
   valores habituales se ven en llano con «Cambiar»; una «Lista para publicar» por campaña reúne landings, flyer,
   enlace y «el bot lo reconoce»; «Aprobar y publicar» enciende evento e inscripción; la IA prepara landing y
   flyer en paralelo con avance en palabras; «Otra landing para otro anuncio» a un clic. El bot reconoce eventos
   nuevos sin script (`"eventos":"*"`).

## Technical Context

**Language/Version**: Java 25 (Spring Boot 4.1.1) · TypeScript con Angular 22 (`crm-ui`) · Python 3.12 (FastAPI,
`conversation-service`) · Node (`landing-service`, Astro + Fastify)

**Primary Dependencies**: Spring Web/JdbcClient/Flyway; Angular signals + `resource`; FastAPI + psycopg;
ng-openapi-gen (cliente de `contracts/openapi-crm.yaml`)

**Storage**: PostgreSQL. CRM: una migración aditiva `V37__consola_unica.sql`. Bot: sin migración (siguiente
libre `019`, no se usa)

**Testing**: `./mvnw verify` · `npm --prefix crm-ui test` (vitest) · `uv run pytest` en `conversation-service`
(incluye `tests/contract/test_openapi.py`) · 112 escenarios `conversation-service/tools/escenarios_whatsapp.py`
sin y con `--con-evento` · `e2e/maestro/01-03` actualizados

**Target Platform**: EC2 con Docker Compose + Caddy (dominio único); laptop de 1366 px como pantalla de uso

**Project Type**: aplicación web (backend Spring + consola Angular + servicio Python del bot + generador Node)

**Performance Goals**: contador de pendientes en < 10 s (sondeo a 5 s); el bot reconoce un evento publicado en
≤ 60 s (intervalo de su worker)

**Constraints**: el bot es la autoridad de mensajes y toma (principio V): el CRM no guarda copia; el bot sigue
atendiendo con el CRM caído; migraciones solo aditivas; puerto falso en `dev` para cada cliente nuevo; sin
segundo login; lenguaje llano; reglas de interacción de [R13](research.md)

**Scale/Scope**: un equipo pequeño (1–5 personas a la vez), una cuenta de WhatsApp; ~10 pantallas tocadas, ninguna
pantalla nueva

## Constitution Check

*GATE: antes de Phase 0 y de nuevo después de Phase 1.*

| Principio | Cómo se cumple | Estado |
|---|---|---|
| I. Consentimiento | Plantilla fuera de 24 h solo con autorización `SERVICIO` nacida de la petición de la persona (`atencion_humana_solicitada`) y solo plantillas de servicio (R3). El alta no toca intake ni consentimiento | Cumple |
| II. Baja irreversible | Sin cambios: la política del bot rechaza envíos a suprimidos (`supresion`) | Cumple |
| III. QR sin datos | Sin cambios | Cumple |
| IV. Puerta sin internet | Sin cambios | Cumple |
| V. Autoridad | Bot = mensajes, historial, toma; el proxy no guarda nada y solo agrega el nombre del contacto (autoridad del CRM). CRM = eventos, campañas, FAQ. La IA no escribe fechas, sedes ni precios (FR-021). Integración solo por contratos | Cumple |
| VI. No romper producción | `/api/intake` intacto; V37 aditiva; `BandejaFalsa` y `GeneradorLandingsFalso` en `dev`; despliegue fuera de esta spec | Cumple |
| VII. Autonomía acotada | Nada se publica sin «Aprobar y publicar»; borradores IA `LISTO` no publican; descartes con motivo; FAQ con quién aprobó | Cumple |
| VIII. Independencia | El bot sigue atendiendo y guardando sin CRM, pero la **atención humana** pasa a depender de la consola del CRM al quitar la 8443 | **Excepción → enmendada**: constitución 3.0.0 del 14/10/2026 (T054; ver Complexity Tracking y R12) |
| Stack | UUIDv7 en tablas nuevas; contratos en `contracts/` en el mismo cambio (propuestos en `specs/011-…/contracts/`); idempotencia y auditoría de solo inserción en alta, publicar, borradores y FAQ; todo en español | Cumple |
| Flujo / dueños | `conversation-service/` pasa por el frente de chatbots; `landing-service/` por el de landing; frentes de implementación con propiedad de archivos disjunta (tasks.md) | Cumple |

**Re-check post-diseño**: sin violaciones nuevas. La única excepción es VIII, justificada abajo y enmendada en la
tarea de constitución (F5).

## Project Structure

### Documentation (this feature)

```text
specs/Draft/011-consola-unica-facil/
├── spec.md
├── plan.md              # este archivo
├── research.md          # R1 inventario blanca→azul, R2 auth, R3 plantillas, R4–R6, R7 alta + BPMN, R8–R13
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── bandeja-crm.yaml          # /api/bandeja/** (proxy CRM → bot)
│   ├── conversation-cambios.yaml # GET /v1/plantillas, TOMAR fuera de ventana, filtro de seguimientos
│   ├── alta-campana-crm.yaml     # altas, preparación, publicar, variantes, borradores
│   └── conocimiento-crm.yaml     # FAQ en Ajustes
├── checklists/
└── tasks.md
```

### Source Code (repository root)

```text
src/main/java/com/renaser/crm/renaser_crm/
├── conversationclient/
│   ├── BandejaConversacion.java, BandejaPropiedades.java, BandejaFalsa.java   # nuevo (F1)
│   ├── IntegracionCredenciales.java                                          # "eventos":"*" (F1)
│   └── PublicacionesConversacion.java                                        # FAQ y datos de campaña en el feed (F3)
├── api/BandejaController.java                                                # nuevo proxy (F1)
├── conocimiento/                                                             # nuevo: FAQ (F3)
├── attendee/GestionEventos.java, api/EventosAdminController.java             # (F4)
├── campanas/aplicacion/{AltaCampana,Preparacion,PublicarCampana,BorradoresIA}.java  # nuevos (F4)
├── campanas/** (GestionCampanas, GestionVariantes, Aprobacion, flyer/…)      # (F4)
└── landingclient/GeneradorLandings.java (+ Falso)                            # nuevo (F4)
src/main/resources/db/migration/V37__consola_unica.sql                        # (F4)

conversation-service/src/renaser_conversacion/
├── dominio/atencion.py, dominio/seguimiento.py, dominio/contratos.py         # (F1)
└── api/plantillas.py (nuevo), api/seguimientos.py, api/app.py                # (F1)

crm-ui/src/app/
├── features/conversations/**  core/conversaciones/**  shared/id.ts  app.ts  app.html  index.html  styles.scss  # (F2)
├── features/contactos/**  features/settings/**  features/kpis/**  features/inicio/**
│   core/kpis/**  core/navegacion/**  core/seguimientos/** (nuevo)  core/conocimiento/** (nuevo)               # (F3)
├── features/eventos/**  features/campanas/**  core/eventos/**  core/campanas/**  app.routes.ts                 # (F4)
└── core/api/** (generado)                                                                                     # (F1)

landing-service/panel/src/{crm.ts,datos-evento.ts,app.ts}                     # (F4)
contracts/openapi-crm.yaml, contracts/openapi-conversation.yaml               # (F1)
deploy/**, conversation-ui/** (se borra), e2e/playwright/**, docs/**, README.md,
.specify/memory/constitution.md                                               # (F5)
```

**Structure Decision**: se mantiene la estructura del repo (backend en la raíz, `crm-ui/`, `conversation-service/`,
`landing-service/`). Ninguna pantalla nueva: la bandeja vive en `features/conversations`, el alta en la ruta
`/eventos/nuevo`, la lista para publicar en `/eventos/:id/campanas`, el seguimiento en la ficha, la FAQ en Ajustes y
las métricas del bot en KPIs. La propiedad de archivos por frente está en [tasks.md](tasks.md#frentes-en-paralelo).

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| Principio VIII: «permitir atención humana sin CRM disponible» deja de cumplirse al quitar la bandeja aparte (8443) | Decisión del dueño (14/10): una sola consola, sin segundo login ni pantallas duplicadas (FR-007a, FR-009, SC-009). Se enmienda la constitución a 3.0.0 (MAJOR) en el mismo cambio, con motivo y Sync Impact Report (R12). **Hecho**: `.specify/memory/constitution.md` 3.0.0 (T054) | Mantener la 8443 como respaldo: el dueño lo descartó porque duplica pantallas, exige otro inicio de sesión y confunde. Mitigación: el webhook llega directo al bot; el bot sigue respondiendo y guardando; lo que espera a una persona vuelve al bot a los 10 min; al volver el CRM todo aparece (SC-006, quickstart Q5) |
| `"eventos":"*"` en la credencial del bot (supera la lista explícita de la spec 002) | FR-018: el bot debe reconocer un evento publicado sin script ni reinicio | Tabla de eventos autorizados por evento: más código y, con una sola cuenta, equivale a «todos». El feed sigue publicando solo eventos publicados con días futuros (R8) |
