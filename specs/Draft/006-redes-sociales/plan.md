# Implementation Plan: Redes sociales en el CRM

**Branch**: `006-redes-sociales` | **Date**: 2026-10-10 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/006-redes-sociales/spec.md`

## Summary

El «Renaser Command Center» pasa a ser la sección «Redes sociales» de la consola, en el grupo
Resultados del menú. Tiene cinco pestañas: Resumen, Contenido, Pipeline, Calendario y Generador.

**Enfoque técnico**:

- **Un módulo nuevo, `redes`, de Spring Modulith.** Reescribe en Java la lógica de `instagram.mjs` y
  `meta.mjs`, detrás de un puerto, `LectorInstagram`, con dos implementaciones (research R1 y R2):
  - la real, `LectorInstagramMeta`, lleva la clave en una cabecera y nunca en la URL, reintenta
    cuando Meta limita el uso y borra la clave de los errores;
  - la falsa, `LectorInstagramFalso`, se usa en `dev` y en `test`.
- **Caché y copia (R3).** Una caché en memoria de 10 minutos y la última copia buena en la tabla
  `redes_copia`, para cuando Meta falla.
- **El pipeline (R4).** Se guarda en `idea_contenido`, con idempotencia, auditoría, quitar sin borrar
  y evento o campaña opcional, comprobada con un puerto `EstadoDeCampanas`.
- **La consola.**
  - Los gráficos se hacen en SVG propio con los tokens, en `shared/graficos/`, con los nombres que la
    004 les había reservado (R6).
  - El pipeline sigue el patrón del tablero de oportunidades.
  - El calendario se hace nuevo, con semana y mes en la hora de Lima.
  - El generador es una función pura con las plantillas del tablero, sin IA (R10).

## Technical Context

**Language/Version**: Java 25 (Spring Boot 4.1, Spring Modulith 2.1.1); TypeScript 6 con Angular 22.1
zoneless y signals.

**Primary Dependencies**: las que ya tiene el proyecto, sin ninguna nueva. Se usan `RestClient`,
Jackson 3 y los hilos virtuales; en la consola, `@angular/aria` (pestañas) y `shared/numeros.ts`.

**Storage**: PostgreSQL con Flyway. Una migración aditiva crea `redes_copia` e `idea_contenido`. Su
número se fija al fusionar; en la rama es `V30` (research R4).

**Testing**:
- JUnit 5 con `PruebaDeIntegracion` (H2), MockMvc, `MockRestServiceServer` para Meta y
  `OutputCaptureExtension` para buscar la clave en los registros;
- Vitest sobre jsdom en la consola;
- Maestro web: un flujo nuevo, `10-redes.yaml`, con el lector falso.

**Target Platform**: EC2 con Docker Compose. Llama a `graph.facebook.com` desde el contenedor de la
aplicación.

**Project Type**: aplicación web, con backend y consola SPA. No toca el agent-service.

**Performance Goals**:
- menos de 2 s con los datos en caché, y menos de 30 s pidiéndolos a Meta (SC-003);
- unas 30 llamadas por cuenta y periodo, con un máximo de 5 a la vez en las publicaciones.

**Constraints**:
- **La clave de Meta** solo vive en el servidor, nunca en la URL, en una respuesta ni en un registro
  (FR-005 y SC-002).
- **Solo lectura en Meta** (FR-006).
- **No se inventa ninguna cifra**: un nulo no pasa a ser cero (FR-012).
- **No se toca `whatsapp/`.** Las variables nuevas no chocan con las `META_*` de WhatsApp.
- **La migración es aditiva** y se aplica tras un respaldo.
- **No se despliega el día de un evento.**

**Scale/Scope**:
- 3 cuentas de Instagram, unas pocas consultas por día y decenas de ideas;
- 1 módulo nuevo, 2 tablas, 8 rutas y 1 puerto en `shared/ports`;
- en la consola, 1 página con 5 pestañas, 5 gráficos y 1 tarjeta de indicador reutilizables.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

En `main` rige la constitución 1.0.0. La 1.0.1, con Java 25 y el reparto por frentes, está en el PR
RENASER-LAB/crm#2.

| Principio | Antes del diseño | Después del diseño |
|---|---|---|
| **I. Consentimiento previo** | No aplica: no se envía ningún mensaje | Igual |
| **II. Baja irreversible** | No aplica | Igual |
| **III. Cero datos personales en el QR** | No aplica | Igual |
| **IV. La puerta funciona sin internet** | No aplica | Igual |
| **V. El CRM es la fuente de verdad** | ✅ Lo de Meta se muestra tal cual, y lo que no da se marca como no disponible (FR-012) | ✅ La fecha de una idea la pone una persona y se guarda en el CRM. El calendario ya no inventa días (FR-022) |
| **VI. No romper producción** | ⚠️ Un puerto externo nuevo (Meta) y una migración | ✅ `LectorInstagramFalso` está activo en `dev` (R2). La migración es aditiva, con respaldo previo y número fijado al fusionar (R4). Sin clave, la aplicación arranca igual. No se toca `/api/intake` |
| **VII. La IA propone, una persona decide** | ✅ No hay IA. Nada se publica en Meta (FR-006 y FR-023) | ✅ El lector solo usa `GET`, y el generador es por plantillas |
| **Stack** | ✅ Java, Spring y Angular, sin dependencias nuevas | ✅ Igual (R3 y R6) |
| **UUIDv7, OpenAPI, auditoría y español** | ✅ | ✅ `idea_contenido.id` es UUIDv7. Las 8 rutas se fusionan en `contracts/openapi-crm.yaml` en su tarea. Hay 4 acciones `IDEA_*` nuevas, y crear es idempotente por `idPeticion` |
| **Un dueño por paquete** | ✅ `redes/` es nuevo y de CRM (Andy). `campanas/` también es de Andy (puerto `EstadoDeCampanas`). No se toca `whatsapp/` ni `agent-service/` | Igual |
| **Pruebas antes de publicar** | ✅ | ✅ Están en la guía de [quickstart.md](quickstart.md) |

**Resultado**: pasa, sin violaciones. Para implementar y desplegar quedan tres condiciones:

1. **Hacer un respaldo de la base antes de desplegar la migración.**
2. **Fijar el número de la migración al fusionar.** Hay que coordinarlo con la 003
   (RENASER-LAB/crm#1) y con la rama `new-chatbot` de Ricardo, que hoy tienen V20–V22 y V20–V26 en
   conflicto entre ellas.
3. **El dueño pone en producción `RENASER_REDES_META_TOKEN`.** Es un secreto: nunca va al repositorio
   ni al chat. Si hace falta tocar AWS (SSM u otro), se le explica antes qué se crea.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/006-redes-sociales/
├── spec.md                 # Especificación, con la entrevista del 10/10
├── plan.md                 # Este archivo
├── research.md             # Fase 0: R1–R11
├── data-model.md           # Fase 1: redes_copia, idea_contenido y los tipos de Meta
├── quickstart.md           # Fase 1: validación de punta a punta
├── contracts/
│   └── redes-api.yaml      # 8 rutas → contracts/openapi-crm.yaml
├── checklists/
│   └── requirements.md     # Calidad de la especificación: 16 de 16
└── tasks.md                # Fase 2 (/speckit-tasks; este comando no lo crea)
```

### Source Code (repository root)

```text
src/main/java/com/renaser/crm/renaser_crm/
├── redes/                                   # módulo nuevo (R1)
│   ├── package-info.java                    # @ApplicationModule(displayName = "Redes sociales")
│   ├── RedesProperties.java                 # renaser.redes.* (R2)
│   ├── dominio/   IdeaContenido, IdeaContenidoRepository, CopiaRedes, CopiaRedesRepository
│   ├── aplicacion/
│   │   ├── LectorInstagram.java             # el puerto, y sus excepciones ClaveMetaInvalida y MetaNoDisponible
│   │   ├── ResumenCuenta.java               # buildDashboard, con el periodo anterior y los nulos
│   │   ├── CacheRedes.java                  # 10 min, un cálculo por clave, y la copia en redes_copia (R3)
│   │   └── IdeasContenido.java              # crear, editar, cambiar de etapa y quitar, con auditoría (R4)
│   ├── infraestructura/
│   │   ├── LectorInstagramMeta.java         # RestClient, Bearer, reintentos y borrar(clave)
│   │   ├── LectorInstagramFalso.java        # dev y test
│   │   └── RedesConfig.java                 # elige la implementación por renaser.redes.modo
│   └── web/       RedesAdminController.java, ManejadorRedes.java
├── shared/ports/EstadoDeCampanas.java       # nuevo: si existe la campaña, su evento y si está archivada
├── campanas/aplicacion/EstadoDeCampanasDb.java   # la implementación (Andy)
└── shared/audit/Acciones.java               # + IDEA_CREADA, IDEA_EDITADA, IDEA_ETAPA, IDEA_QUITADA

src/main/resources/
├── db/migration/V30__redes_sociales.sql     # número provisional (R4)
├── application.yaml                         # + renaser.redes.*
└── application-dev.yaml                     # + renaser.redes.modo: fake

deploy/compose.yaml, deploy/env.ejemplo      # + RENASER_REDES_* (sin valores)

src/test/java/com/renaser/crm/renaser_crm/redes/
    LectorInstagramMetaTest, ResumenCuentaTest, CacheRedesTest, RedesAdminIT, IdeasContenidoIT,
    MigracionRedesIT

crm-ui/src/app/
├── core/navegacion/navegacion.ts            # «Redes sociales» de PROXIMAMENTE a Resultados (R9)
├── app.routes.ts                            # + /redes
├── core/redes/
│   ├── redes-api.ts                         # HttpClient + firstValueFrom, con sus tipos
│   ├── formato.ts                           # fechas en Lima y variación en pp (R8)
│   └── generador.ts                         # las plantillas del tablero (R10)
├── shared/graficos/linea.ts, donut.ts, barras-embudo.ts, columnas.ts   # R6, los de la 004
├── shared/ui/indicador.ts                   # tarjeta con variación (R6)
└── features/redes/
    ├── redes-page.ts                        # cabecera (cuenta, periodo, Actualizar, avisos) y pestañas
    ├── resumen-redes.ts, contenido-redes.ts, pipeline-redes.ts, calendario-redes.ts, generador-redes.ts
    └── *.spec.ts

e2e/maestro/10-redes.yaml                    # nuevo, con el lector falso
contracts/openapi-crm.yaml                   # se amplía en la misma tarea que cada ruta
```

**Structure Decision**:
- **El backend** va en un módulo propio, `redes`, al lado de `campanas` (R1). Lo único que toca fuera
  de él es el puerto en `shared/ports` y su implementación en `campanas`.
- **La consola** sigue la convención de las features: la página en `features/redes/`, la API y la
  lógica pura en `core/redes/`, y lo reutilizable en `shared/`.

## Complexity Tracking

No hay violaciones de la constitución que justificar.
