# Implementation Plan: Campañas con landing HTML por evento (v2)

**Branch**: `001-campanas-landing-html` | **Date**: 2026-09-30 | **Spec**: [spec.md](spec.md) (aprobada el 30/09 tras 5 clarificaciones)

**Input**: Feature specification from `specs/Draft/001-campanas-landing-html/spec.md`

## Summary

Se añade el módulo `campanas`, con la jerarquía Evento → Campaña (día opcional) → Variante →
Versión:

- **HTML**: se guarda en S3 y cada versión nueva se revisa. La revisión es un detector
  determinista en Java más el agente `revisar_landing`, y lo que encuentra bloquea la aprobación.
- **Entrega**: el CRM entrega un **HTML final** descargable y reproducible con el registro de
  producción (`POST /api/intake`) ya inyectado y el código de la variante para atribuir. No hay
  URL pública: el despliegue es una funcionalidad aparte.
- **Bot**:
  - reconoce el enlace de WhatsApp de la campaña, `(c:código)`;
  - sin código, busca el origen del teléfono en la base;
  - lleva a cada persona por la ruta de su campaña (flujos V13 con `campana_id`, editables en la
    consola);
  - sin rastro, ofrece los próximos eventos;
  - cualquier ruta puede terminar en la inscripción por chat que ya existe, atribuida.

## Technical Context

**Language/Version**: Java 21 (Spring Boot 4.1 + Modulith), TypeScript (Angular 22, esbuild),
Python 3.12 (agent-service).

**Primary Dependencies**: se añaden `software.amazon.awssdk:s3` (BOM 2.34.x) y `org.jsoup:jsoup`
1.21. Se reutilizan Flyway, Jackson 3, RestClient, LangGraph, DeepSeek y LangSmith.

**Storage**: PostgreSQL, con V17 aditiva (8 tablas o columnas nuevas, JSON en `text` por H2). S3
para el HTML, con un fake en disco en dev y test.

**Testing**: JUnit 5 + AssertJ + MockMvc sobre H2 (modo PostgreSQL), `EstructuraModulithTest`,
Vitest (`ng test`) y pytest.

**Target Platform**: EC2 t3 con Docker Compose (app, agente, Postgres y Caddy). Sin cambios de
Caddy: no hay host nuevo.

**Project Type**: aplicación web (backend, SPA de consola y servicio de agente).

**Performance Goals**:
- revisión completa en menos de 50 s (determinista en menos de 1 s, IA con 45 s de presupuesto);
- `OrigenDelContacto`: menos de 20 ms (4 consultas indexadas por teléfono, corta en la primera);
- HTML final (hasta 5 MB) en menos de 2 s.

**Constraints**:
- el HTML subido nunca se ejecuta en el origen de la consola;
- el bot no inicia conversaciones;
- con `renaser.campanas.bot=false`, el bot se comporta byte a byte como en `main`;
- no se despliega el día de un evento.

**Scale/Scope**: decenas de eventos al año, 1–7 campañas por evento, 1–4 variantes por campaña,
hasta 20 versiones por variante y cientos de mensajes por hora en picos.

## Constitution Check

| Principio | Cómo se cumple | Estado |
|---|---|---|
| I Consentimiento | El HTML final usa `registro.js` con casilla obligatoria. La inscripción por chat mantiene «SÍ, ACEPTO». `/api/intake` no afloja nada | ✅ |
| II Baja irreversible | La baja se resuelve en `InboundDespachador` antes de todo lo nuevo. Las rutas de campaña no la tocan | ✅ |
| III QR sin datos | Sin cambios | ✅ |
| IV Puerta offline | Sin cambios | ✅ |
| V El CRM manda | La revisión compara el HTML con el CRM. El mapeo apunta a `dia_evento` por id y la fecha registrada sale del CRM | ✅ |
| VI No romper prod | V17 aditiva y nullable. Las consultas de flujos por evento filtran `campana_id IS NULL`, con test de regresión. El texto `(slug)` no cambia y `(c:…)` es un contrato aparte con su test. Interruptor `renaser.campanas.bot` apagado por defecto. Fakes de S3 y del agente | ✅ |
| VII La IA propone | El agente no edita ni aprueba. Descartes y aprobación sin IA quedan en la auditoría | ✅ |
| Nada proactivo (memoria del proyecto: riesgo de baneo) | Todo ocurre al recibir un mensaje, dentro de la ventana de 24 h | ✅ |
| UUIDv7 / contratos / auditoría | `Uuid7`, fragmentos en `contracts/` que se fusionan en `openapi-*.yaml` y 16 acciones de auditoría | ✅ |

Revisado después del diseño: sin violaciones.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/001-campanas-landing-html/
├── spec.md  plan.md  research.md  data-model.md  quickstart.md
├── contracts/campanas-api.yaml  contracts/agent-revisar-landing.yaml  contracts/bot-texto-campana.md
├── checklists/requirements.md
└── tasks.md   (/speckit-tasks)
```

### Source Code (repository root)

```text
src/main/java/com/renaser/crm/renaser_crm/
├── shared/Uuid7.java                                   # ✔ escrito
├── shared/ports/AtribucionSink.java                    # intake y bot → campanas
├── shared/ports/OrigenDelContacto.java                 # bot → campanas
├── campanas/
│   ├── CampanasProperties.java                         # ✔ escrito (se ajusta: api-base, bot, revision-async)
│   ├── dominio/        Campana, Variante, Version, Revision, Hallazgo, Atribucion (+ repos), CodigoPublico
│   ├── aplicacion/     GestionCampanas, GestionVariantes, Aprobacion, AtribucionCampanas,
│   │                   OrigenDelContactoDb, EmbudoCampanas, RutaDeCampana, EventosDeCampanas, MapeoJson
│   ├── revision/       LectorLanding ✔, DetectorFechas ✔, DetectorFormulario, DetectorDiaDeCampana,
│   │                   HuellaEvento ✔, RevisorIa ✔, RevisorLanding
│   ├── montaje/        MontadorLanding (encauzar + inyección en línea), GuionRegistro (lee registro.js)
│   ├── infraestructura/ AlmacenLandings ✔ (S3 ✔, disco ✔), RevisorIaHttp ✔, RevisorIaFalso ✔
│   └── web/            CampanasAdminController, VariantesAdminController, ManejadorCampanas
├── intake/IntakeService.java, SolicitudIntake.java     # + origen.campana → AtribucionSink
├── intake/InscripcionPorWhatsApp.java                  # + origen (campaña, variante, día) en inscripcion_chat
├── agentclient/application/PuenteAgente.java           # + paso EntradaPorCampana (tras la inscripción, antes del menú)
├── agentclient/application/EntradaPorCampana.java      # nuevo
├── agentclient/application/MenuDelBot.java             # + origen: ruta de campaña / próximos eventos
├── attendee/RespuestasDelBot.java, RespuestaDelBot.java, Interesados.java, RecorridosDelBot.java  # + campana_id
└── api/BotAdminController.java, ContactoFicha.java     # + campanaId; campaña en la ficha
src/main/resources/db/migration/V17__campanas.sql      # se reescribe (aún sin desplegar)

agent-service/src/event_agent/agents/revisar_landing/  # ✔ escrito (14 tests propios; 132 en todo agent-service)

crm-ui/src/landing/registro.ts                         # + campana/version, modo vista-previa
crm-ui/tools/construir-guion.mjs                       # → public/landing/registro.{js,css}
crm-ui/src/app/core/campanas/                          # cliente API
crm-ui/src/app/features/campanas/                      # campañas del evento, variante (subir, vista previa,
                                                       #   hallazgos, mapeo, aprobar/descargar), enlace WA, ruta
crm-ui/src/app/features/bot/                           # selector Evento | Campaña en el editor existente
```

**Structure Decision**: módulo Modulith propio (`campanas`) con puertos hacia afuera (almacén, IA)
y hacia adentro (`AtribucionSink` y `OrigenDelContacto` en `shared/ports`). Así `intake` y
`agentclient` no dependen de `campanas` y `EstructuraModulithTest` sigue en verde. El código ya
escrito que sirve se conserva (✔). V17 y las entidades se rehacen con el modelo de variantes:
nunca se desplegaron, así que reescribir V17 es seguro.

## Complexity Tracking

| Añadido | Por qué | Alternativa más simple descartada |
|---|---|---|
| Dos puertos nuevos en `shared/ports` | Evitar que `intake` y `agentclient` dependan de `campanas` (Modulith) | Llamar directo a `campanas`: rompe `EstructuraModulithTest` y acopla módulos |
| Interruptor `renaser.campanas.bot` | Tocar el camino del bot en producción sin riesgo, y el miedo al baneo | Desplegar encendido: si algo falla, el bot contesta mal a gente real |
