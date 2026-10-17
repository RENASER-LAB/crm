# Implementation Plan: Grupos de WhatsApp por zona, campaña y evento

**Branch**: `013-grupos-whatsapp` | **Date**: 2026-10-15 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/013-grupos-whatsapp/spec.md`

## Summary

El **CRM** guarda los grupos (CRUD en `/api/admin/grupos-whatsapp`, tabla `grupo_whatsapp`) y los asigna a un
evento o a una campaña (`grupo_whatsapp_id`). Los publica al bot por el feed que ya existe
(`PublicacionesConversacion`): un **catálogo** `grupos:catalogo` (tipo `GRUPOS`, sin caducidad, visible para toda
credencial) y, en los hechos de cada campaña, su **grupo efectivo**. La **consola** gana una tarjeta en Ajustes
(mismo patrón que «Lo que el bot sabe en general»), un selector en la campaña y en el evento, y un renglón
informativo en «Lista para publicar». El **bot** gana `dominio/grupos.py`: un módulo único que, dada la
situación de la persona (ciudad recordada, ciudad dicha, campaña), decide el enlace con las reglas del spec
(ciudad → fuera del Perú → campaña → evento → general), pregunta la ciudad cuando falta, detecta mudanzas, pregunta
cuando la campaña es de otra ciudad y no repite un enlace ya mandado. Captación, `UNIRSE_GRUPO` y «quiero unirme
al grupo» lo usan. Detalle de decisiones en [research.md](research.md).

## Technical Context

**Language/Version**: Java 25 (Spring Boot 4.1.1) · TypeScript/Angular (`crm-ui`) · Python 3.12 (FastAPI,
`conversation-service`)

**Primary Dependencies**: Spring Web/JdbcClient/Flyway/Modulith; Angular signals y `ng-openapi-gen`; FastAPI +
psycopg. Sin dependencias nuevas.

**Storage**: PostgreSQL. CRM: `V39__grupos_whatsapp.sql` (tabla y dos columnas opcionales; la auditoría usa la tabla común). Bot:
`020_grupos_whatsapp.sql` (envíos y elecciones). Ambas solo aditivas (verificado: últimas V38 y 019).

**Testing**: `./mvnw clean verify` (IT con Postgres en 15435) · `npm --prefix crm-ui test` y build ·
`uv run pytest` (15434) y `uv run ruff check` · 112 escenarios con motor falso · suite de recorridos con motor
falso · escenarios nuevos de grupos (`evals/escenarios-grupos.json`) · Playwright local (`e2e/playwright/`).
Con DeepSeek real solo una corrida de ≤ 10 escenarios de grupos al final.

**Target Platform**: EC2 (Docker Compose + Caddy); consola en laptop de 1366 px

**Project Type**: aplicación web (CRM Spring + consola Angular + bot Python)

**Performance Goals**: el bot usa un cambio de grupos en ≤ 60 s (intervalo del worker de conocimiento); elegir el
grupo no llama al modelo.

**Constraints**: la IA no elige ni redacta el enlace; un enlace por respuesta; BAJA, toma humana, calendario y
ventana de 24 h por encima; sin CRM el bot sigue con el último catálogo; puerto falso en `dev` (el feed ya lo
tiene); sin pantalla nueva; reglas R13; migraciones solo aditivas; nada contra 5433/5434.

**Scale/Scope**: decenas de grupos; miles de conversaciones.

## Constitution Check

| Principio | Cómo se cumple | Estado |
|---|---|---|
| I. Consentimiento | El grupo se da solo a quien escribió y dentro de la ventana de 24 h (respuesta); no hay envío proactivo ni inscripción nueva | ✅ |
| II. Baja irreversible | La supresión por BAJA se evalúa antes de cualquier respuesta (`Cola.tomar` y `completar`); el módulo de grupos no la elude | ✅ |
| III/IV. QR y puerta | No se tocan | ✅ |
| V. Autoridad | CRM: grupos, enlaces, asignación a evento/campaña; bot: elegir según la situación de la persona, ciudad y envíos. Integración por feed (sin acceso del bot a tablas del CRM); publicaciones con fuente, revisión y vigencia | ✅ |
| VI. No romper producción | V39 y 020 aditivas; `grupo_whatsapp_id` NULL = comportamiento actual (general); tipo `GRUPOS` y hechos nuevos son opcionales; `POST /api/intake` y el texto de entrada intactos | ✅ |
| VII. Autonomía acotada | El enlace lo pone el código desde el dato publicado; la IA no interviene; auditoría con actor | ✅ |
| VIII. Independencia | El bot guarda el catálogo recibido y atiende sin CRM; ciudad y envíos son del bot | ✅ |
| Stack | UUIDv7; OpenAPI actualizado en el mismo cambio; auditoría de solo inserción; español | ✅ |
| Flujo de trabajo | Conventional Commits sin atribución; `conversation-service/` es del frente de chatbots (revisión de Kuchao); CRM y consola, Andy | ✅ (anotar en el PR) |

**Re-check post-diseño**: sin violaciones.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/013-grupos-whatsapp/
├── plan.md · research.md · data-model.md · quickstart.md · tasks.md
├── checklists/requirements.md
└── contracts/grupos.md          # forma del feed (catálogo y hechos de campaña) y del CRUD
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V39__grupos_whatsapp.sql
src/main/java/com/renaser/crm/renaser_crm/
├── grupos/                          # NUEVO módulo: GrupoWhatsapp, GruposRepository, GestionGrupos, Enlace, Ciudades,
│                                    #   GruposAdminController, AsignacionesAdminController, ManejadorGrupos
├── conversationclient/PublicacionesConversacion.java   # + catálogo GRUPOS y grupo efectivo en CAMPANA
├── campanas/aplicacion/Preparacion.java                # + renglón «grupo» (informativo)
├── devsupport/…                                         # semilla dev: Arequipa, Cusco, Fuera del Perú
└── shared/audit/Acciones.java                           # + GRUPO_*
contracts/openapi-crm.yaml · contracts/openapi-chatbot-integration.yaml
crm-ui/src/app/
├── core/grupos/                     # NUEVO cliente + reglas (enlace, ciudades)
├── features/settings/grupos-whatsapp.ts      # NUEVA tarjeta en Ajustes
├── features/shared o campanas/selector-grupo.ts  # NUEVO selector reutilizable
├── features/campanas/{campana-form.ts,lista-publicar.ts}  # + selector y renglón
└── features/eventos/evento-editor.ts                       # + selector
conversation-service/
├── migrations/020_grupos_whatsapp.sql
├── src/renaser_conversacion/dominio/{grupos.py(NUEVO),captacion.py,recorridos.py,contratos.py,modelos.py}
├── src/renaser_conversacion/workers/{turnos.py,cola.py}
├── evals/escenarios-grupos.json · tests/{unit,integration}/test_grupos*.py
└── tools/escenarios_whatsapp.py                              # + semilla de grupos
e2e/playwright/tests/grupos.spec.ts
```

**Structure Decision**: se mantiene la estructura; el código nuevo vive en un módulo propio por lado
(`grupos/` en Java, `dominio/grupos.py` en el bot, `settings/grupos-whatsapp.ts` en la consola). Al ser un
módulo Modulith, `PublicacionesConversacion` y `Preparacion` leen `crm.grupo_whatsapp` por SQL (como ya hacen
con `campana` y `conocimiento_faq`) y no importan `grupos`.

## Complexity Tracking

| Decisión | Por qué hace falta | Alternativa más simple descartada porque |
|---|---|---|
| Tabla de envíos y elecciones en el bot (020) | Recordar qué enlace se mandó y qué eligió para cada campaña, sin tocar la ciudad guardada | Deducirlo del historial de mensajes por texto es frágil y no guarda la elección |
| Catálogo como una publicación aparte (`grupos:catalogo`) en vez de un `facts` por campaña | La ciudad decide antes que la campaña, y la ciudad necesita todos los grupos | Repetir el catálogo en cada campaña multiplica revisiones y no sirve a la captación sin campaña |
