# Implementation Plan: Editor del flyer, simple y tipo Canva

**Branch**: `005-editor-flyer` | **Date**: 2026-10-09 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/005-editor-flyer/spec.md`

## Summary

La 005 cambia la página larga del flyer de la 003 por una pantalla de una sola vista, que se
entrega por partes, una por historia:

- **Historias 1 y 2.** El flyer grande al centro; arriba, el formato y «Descargar»; abajo, la tira
  de versiones; y a la izquierda, las pestañas Diseños, Texto, Foto, Datos y Chat. Reutiliza las
  piezas de la 003 dentro de las pestañas, y en Diseños crea una versión con el mismo texto en otro
  diseño.
- **Historia 3.** Mover y cambiar el tamaño de los bloques, en cada formato por separado.
- **Historias 4 y 5.** Escribir el texto sobre el propio flyer, y colores y letras libres.

**Enfoque técnico**:
- **Dónde se guarda.** La maquetación va en una tabla nueva, `flyer_maquetacion` (V24, solo
  aditiva), con una fila por versión y formato que guarda solo lo cambiado respecto del diseño
  (research R1). El contenido de `flyer_version` no cambia, así que FR-012 enmendado se cumple sin
  tocar la 003.
- **La plantilla.** La plantilla SVG de cada diseño acepta la maquetación como parámetro opcional.
  Sin él, sale idéntica byte a byte a la de hoy. Con él, agrupa cada bloque en un
  `<g data-bloque>`, le aplica su posición, escala, colores y letra, y devuelve las cajas de los
  bloques (R2). El lienzo y el PNG usan el mismo SVG.
- **La edición.** Una capa de edición encima del flyer, con eventos de puntero propios, guías,
  teclado y deshacer (R3), sin dependencias nuevas.
- **El guardado.** Automático a los 1,5 s, con concurrencia optimista por revisión, idempotencia
  por `idPeticion` y un rastro de auditoría por guardado (R4).
- **Los avisos.** Los calcula la consola con una función pura, y nunca bloquean (R6).

## Technical Context

**Language/Version**:
- Java 25 (Spring Boot 4.1, Spring Modulith);
- TypeScript 6 con Angular 22.1 zoneless y signals.

**Primary Dependencies**: las de la 003, sin ninguna nueva.
- En la consola, `@angular/cdk` 22.1.8 (solo `LiveAnnouncer`) y `@angular/aria` 22.1.8 (las
  pestañas), que ya están instalados.
- Las letras son las de `@fontsource` que ya carga `angular.json`.

**Storage**:
- PostgreSQL con Flyway: la V24 añade `flyer_maquetacion`.
- El JSON va en `text`, por las pruebas sobre H2.

**Testing**:
- JUnit 5 con `PruebaDeIntegracion` (H2) y MockMvc en el backend;
- Vitest sobre jsdom en la consola;
- Maestro 2.11 web para los e2e: se actualizan el 07 y el 08, y se añade el 09.

**Target Platform**: la misma de la 003, EC2 con Docker Compose. El editor necesita un navegador de
escritorio de 1024 px o más.

**Project Type**: aplicación web con backend y consola SPA. La 005 no toca el agent-service.

**Performance Goals**:
- arrastrar sin retraso perceptible, sin recomponer el SVG en cada movimiento (SC-106);
- cambiar de formato o de versión en menos de 2 s, como en la 003;
- guardar en segundo plano, a los 1,5 s del último cambio.

**Constraints**:
- ninguna de las 143 pruebas de la plantilla de la 003 puede cambiar de resultado;
- el PNG sale idéntico al lienzo (SC-103);
- `flyer_version` no se actualiza;
- V24 solo se aplica después de un respaldo;
- en 1366 × 768 no se desplaza la página (SC-102);
- no se despliega el día de un evento.

**Scale/Scope**:
- un solo usuario de consola hoy, y hasta 3 maquetaciones por versión;
- entre 15 y 60 versiones por flyer;
- 1 tabla nueva, 2 rutas nuevas y 1 campo aditivo;
- 6 componentes nuevos en la consola, y `panel-flyer.ts` con otra plantilla.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

Se comprueba contra la constitución 1.0.1.

| Principio | Antes del diseño | Después del diseño |
|---|---|---|
| **I. Consentimiento previo** | No aplica: el flyer no envía mensajes | Igual |
| **II. Baja irreversible** | No aplica | Igual |
| **III. Cero datos personales en el QR** | El flyer no lleva QR (FR-029 de la 003, FR-117) | Igual: la maquetación no añade elementos |
| **IV. La puerta funciona sin internet** | No aplica | Igual |
| **V. El CRM es la fuente de verdad** | ✅ Las fechas, horas y sedes siguen saliendo de la campaña. La maquetación no las escribe (FR-117 y FR-121) | ✅ Mover un dato puede ocultarlo, pero nunca enseña uno que la campaña no respalde. «Fuera del lienzo» lo avisa (R6) |
| **VI. No romper producción** | ⚠️ V24 exige un respaldo previo | ✅ V24 es aditiva, la API solo crece y no hay puertos externos nuevos. El respaldo queda como tarea previa obligatoria |
| **VII. La IA propone, una persona decide** | ⚠️ Los avisos de maquetación no bloquean la descarga | ✅ No es una violación (R6): ningún agente los produce, los hallazgos de la 003 siguen bloqueando igual, la maquetación no cambia el texto, y que los avisos no bloqueen lo decidió el dueño (entrevista del 07/10). En Diseños no se llama a la IA |
| **Stack** | ✅ Sin dependencias ni proveedores nuevos | ✅ Igual (R3 y R10) |
| **UUIDv7, OpenAPI, auditoría y español** | ✅ | ✅ `flyer_maquetacion.id` es UUIDv7. Las dos rutas y el campo `actor` se fusionan en `contracts/openapi-crm.yaml` en la misma tarea que los crea. Hay dos acciones nuevas, `FLYER_MAQUETACION` y `FLYER_DISENO`, ambas idempotentes por `idPeticion` |
| **Un dueño por paquete** | ✅ Todo es de CRM y flyers (Andy). No se toca `agent-service/` ni `whatsapp/` | Igual |
| **Pruebas antes de publicar** | ✅ `./mvnw verify` y `ng test` | ✅ Están en la guía de [quickstart.md](quickstart.md). `uv run pytest` no cambia |

**Resultado**: pasa, sin violaciones. Para implementar quedan dos condiciones:

1. **Hacer un respaldo de la base antes de desplegar V24**, como con V21 a V23.
2. **Fusionar antes la 003** (RENASER-LAB/crm#1), porque la 005 parte de su rama y enmienda su FR-012.

La concurrencia optimista es nueva en el proyecto (R4), pero no contradice ninguna regla.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/005-editor-flyer/
├── spec.md                        # Especificación (/speckit-specify), con la entrevista del 07/10
├── plan.md                        # Este archivo
├── research.md                    # Fase 0: 10 decisiones (R1–R10)
├── data-model.md                  # Fase 1: V24, flyer_maquetacion y su JSON
├── quickstart.md                  # Fase 1: validación de punta a punta
├── contracts/
│   └── maquetacion-api.yaml       # 2 rutas nuevas y actor en /versiones/manual → contracts/openapi-crm.yaml
├── checklists/
│   └── requirements.md            # Calidad de la especificación: 16 de 16
└── tasks.md                       # Fase 2 (/speckit-tasks; este comando no lo crea)
```

### Source Code (repository root)

```text
src/main/java/com/renaser/crm/renaser_crm/
├── campanas/flyer/
│   ├── dominio/
│   │   ├── MaquetacionFlyer.java              # nueva: entidad de flyer_maquetacion, con @Version
│   │   └── MaquetacionFlyerRepository.java    # nueva
│   ├── aplicacion/
│   │   ├── MaquetacionesFlyer.java            # nueva: guardar, revisión, huella, bloques cambiados y auditoría
│   │   ├── AjustesDeBloque.java               # nueva: validación del JSON (claves, rangos, colores, 16 KB)
│   │   ├── CorreccionFlyer.java               # + otroDiseno(...), el actor del cuerpo y la copia de la maquetación (FR-118)
│   │   ├── ChatFlyer.java                     # + la copia de la maquetación de la base (FR-118)
│   │   ├── DescargasFlyer.java                # + marca descargada_en y descargada_revision
│   │   └── ConsultaFlyer.java                 # + maquetaciones y maquetacionCambiada en las vistas
│   └── (infraestructura/ no cambia)
├── campanas/web/FlyerAdminController.java     # + PUT …/maquetaciones/{formato} y POST …/diseno
└── shared/audit/Acciones.java                 # + FLYER_MAQUETACION y FLYER_DISENO

src/main/resources/db/migration/V24__flyer_maquetacion.sql   # solo aditiva

src/test/java/com/renaser/crm/renaser_crm/
├── PruebaDeIntegracion.java                   # + flyer_maquetacion en TABLAS
└── campanas/flyer/
    ├── FlyerMaquetacionIT.java                # nueva
    ├── DisenoFlyerIT.java                     # nueva
    ├── MigracionMaquetacionIT.java            # nueva: V24 aditiva y sus CHECK
    ├── AjustesDeBloqueTest.java               # nueva
    └── DescargasFlyerIT.java, FlyerAdminIT.java   # se amplían

crm-ui/src/app/features/campanas/flyer/
├── maquetacion.ts            # nuevo: tipos, ids de bloque, letras (R10) y estiloDe()
├── plantilla-congelada.spec.ts      # nuevo (T002): el SVG de hoy, congelado
├── __congelados__/                  # nuevo (T002): los 12 SVG de referencia (4 diseños × 3 formatos)
├── maquetacion-plantilla.spec.ts    # nuevo (T021–T024): los diseños con maquetación
├── avisos-maquetacion.ts     # nuevo: los seis avisos (R6), función pura
├── plantilla.ts, diseno-dorado.ts, diseno-claro.ts, diseno-retrato.ts, svg-flyer.ts
│                             # + parámetro opcional maquetacion, <g data-bloque> y cajas (R2)
├── para-plantilla.ts         # componerVersion pasa la maquetación
├── barra-flyer.ts            # nuevo: formato, guardado, deshacer, descargar y costo
├── pestanas-flyer.ts         # nuevo: Diseños, Texto, Foto, Datos y Chat
├── disenos-flyer.ts          # nuevo: el mismo texto en otro diseño (FR-108)
├── lienzo-flyer.ts           # nuevo: el SVG, hallazgos, barra de la versión y capa de edición (R3)
├── tira-versiones.ts         # nuevo: junta miniaturas e historial (FR-103)
├── editor-maquetacion.ts     # nuevo: estado de la maquetación, pila de deshacer y guardado (R4)
├── panel-flyer.ts            # conserva el estado y cambia su plantilla por la rejilla (R8)
├── editor-contenido.ts       # sin su vista previa propia; ahora es la pestaña Texto
├── flyer.service.ts          # + guardarMaquetacion, otroDiseno y actor en manual
└── *.spec.ts                 # Vitest: los nuevos y panel-flyer.spec.ts

e2e/maestro/07-flyer.yaml, 08-flyer-chat.yaml   # se actualizan a la pantalla nueva
e2e/maestro/09-flyer-editor.yaml                # nuevo: mover un bloque, aviso, guardado y descarga
contracts/openapi-crm.yaml                      # se amplía en la misma tarea que cada ruta
```

**Structure Decision**: se usan las carpetas de la 003. El backend queda en el subpaquete
`campanas/flyer` (R1 de la 003). La consola queda en `features/campanas/flyer`, con
`panel-flyer.ts` como componente de la ruta, que sigue siendo dueño del estado (R8).

## Complexity Tracking

No hay violaciones de la constitución que justificar.
