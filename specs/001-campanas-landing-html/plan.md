# Implementation Plan: Campañas con landing HTML por evento

**Branch**: `001-campanas-landing-html` | **Date**: 2026-09-30 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/001-campanas-landing-html/spec.md`

## Summary

Se añade un módulo `campanas` al CRM. Cada evento tiene N campañas y cada campaña tiene versiones
inmutables de su HTML en S3. Al subir una versión, un revisor de dos capas (detector determinista
en Java y un agente nuevo `revisar_landing` en agent-service) compara las fechas, horas y sede con
el evento y bloquea la publicación mientras haya hallazgos abiertos. Al publicar, el CRM sirve la
landing en `/c/{codigo}`, en un host aparte, con `registro.js` inyectado. Se reutiliza
`POST /api/intake` tal cual, con dos campos opcionales de atribución. El bot identifica la campaña
por el asistente, sin tocar el texto contrato.

## Technical Context

**Language/Version**: Java 21 (Spring Boot 4.1 + Modulith), TypeScript (Angular 22, esbuild) y Python
3.12 (agent-service).

**Primary Dependencies**: se añaden `software.amazon.awssdk:s3` y `org.jsoup:jsoup`. Se
reutilizan Flyway, LangGraph, DeepSeek y LangSmith.

**Storage**: PostgreSQL, con V17 aditiva (metadatos), y S3 para el HTML (fake en disco en `dev`).

**Testing**: JUnit + Spring Modulith test + MockMvc (H2/PG), `ng test` (Vitest) y pytest.

**Target Platform**: EC2 t3 con Docker Compose (app, agente, Postgres y Caddy).

**Project Type**: aplicación web (backend, consola SPA y servicio de agente).

**Performance Goals**: `/c/{codigo}` en caliente por debajo de 50 ms en el servidor (HTML montado
en caché) y una landing de 900 KB comprimida por Caddy a ~650 KB. Revisión completa en menos de
45 s.

**Constraints**: nada del HTML subido se ejecuta en el origen de la consola. Hay que caber en la
memoria de la t3 (caché de 64 MB como máximo). No se despliega el día de un evento.

**Scale/Scope**: decenas de eventos al año, entre 1 y 5 campañas por evento, hasta 20 versiones
por campaña y picos de unos cientos de visitas por minuto tras un anuncio.

## Constitution Check

| Principio | Cómo se cumple | Estado |
|---|---|---|
| I Consentimiento | Se reutiliza `registro.js` con su casilla obligatoria. `/api/intake` no cambia su validación | ✅ |
| II Baja irreversible | No se toca: el intake sigue rechazando `SUPRIMIDO` | ✅ |
| III QR sin datos | No se toca | ✅ |
| IV Puerta offline | No se toca | ✅ |
| V El CRM manda | La revisión compara el HTML con el CRM. El mapeo apunta a `dia_evento` por id y la fecha que se registra sale del CRM, no del HTML | ✅ |
| VI No romper prod | V17 solo aditiva. `origen.campana` es opcional y un código desconocido se ignora. El texto contrato no cambia. Fakes de S3 y del agente en `dev`. `npm run landing` sigue igual | ✅ |
| VII La IA propone | El agente no edita el HTML ni publica. Los bloqueos solo se levantan con una versión nueva o un descarte auditado. Sin IA, publicar exige confirmación manual auditada | ✅ |
| UUIDv7 / contratos / auditoría | `Uuid7` propio, fragmentos en `contracts/` que se fusionan en `openapi-*.yaml` y 11 acciones de auditoría nuevas | ✅ |

Revisado después del diseño: no hay violaciones y la tabla de complejidad queda vacía.

## Project Structure

### Documentation (this feature)

```text
specs/001-campanas-landing-html/
├── plan.md  research.md  data-model.md  quickstart.md
├── contracts/campanas-api.yaml  contracts/agent-revisar-landing.yaml
└── tasks.md   (lo genera /speckit-tasks)
```

### Source Code (repository root)

```text
src/main/java/com/renaser/crm/renaser_crm/
├── shared/Uuid7.java                         # generador v7
├── shared/ports/AtribucionSink.java          # intake → campanas sin ciclo
├── campanas/
│   ├── package-info.java                     # @ApplicationModule
│   ├── dominio/      Campana, CampanaVersion, Revision, Hallazgo, Atribucion (+ repos), CodigoPublico
│   ├── aplicacion/   GestionCampanas, PublicacionCampanas, AtribucionCampanas, EmbudoCampanas
│   ├── revision/     LectorLanding (jsoup), DetectorIncongruencias, DetectorFechas,
│   │                 RevisorLanding (@Async), HuellaEvento, RevisorIa (puerto)
│   ├── montaje/      MontadorLanding (encauzar + inyección), CacheLandings
│   ├── infraestructura/ AlmacenLandings (puerto), AlmacenLandingsS3, AlmacenLandingsEnDisco,
│   │                 RevisorIaHttp, RevisorIaFalso
│   └── web/          CampanasAdminController, LandingPublicaController
├── intake/IntakeService.java                 # + AtribucionSink (opcional)
└── intake/InscripcionPorWhatsApp.java        # + toque de campaña
src/main/resources/db/migration/V17__campanas.sql

agent-service/src/event_agent/agents/revisar_landing/  graph.py prompts.py guards.py
agent-service/tests/test_revisar_landing.py

crm-ui/src/landing/registro.ts               # + campana/version/modo vista previa
crm-ui/tools/construir-guion.mjs             # → public/landing/registro.{js,css}
crm-ui/src/app/core/campanas/                # cliente API
crm-ui/src/app/features/campanas/            # lista, detalle, vista previa, hallazgos, mapeo, publicar

deploy/Caddyfile                              # + host {$DOMINIO_LANDINGS}
deploy/env.ejemplo                            # + DOMINIO_LANDINGS, RENASER_CAMPANAS_S3_BUCKET
```

**Structure Decision**: módulo Modulith propio, `campanas`, con puertos hacia afuera (almacén e
IA), igual que `agentclient`. Depende de `attendee` (lectura de eventos y días) y de `shared`.
`intake` solo conoce el puerto `AtribucionSink`.

## Complexity Tracking

Sin violaciones.
