# Implementation Plan: Rediseño del panel del CRM

**Branch**: `004-rediseno-panel-crm` | **Date**: 2026-10-02 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/Draft/004-rediseno-panel-crm/spec.md`

## Summary

La consola toma el aspecto de las capturas de referencia: lateral marino, área clara con tarjetas
blancas y acento azul. El menú se ordena por el flujo de campaña, Inicio pasa a ser un tablero útil
y Conversaciones, una bandeja de tres columnas con búsqueda global. Todo con datos reales y con
«Próximamente» para lo que el CRM no hace.

El enfoque técnico mantiene la base de la consola:
- **Componentes propios** sobre los tokens SCSS, con el aspecto de Zard UI y HeroUI. El
  comportamiento accesible sale de `@angular/aria` y `@angular/cdk` 22.1, sin Tailwind.
- **Gráficos en SVG propio**, con su tabla accesible detrás.
- **Siete endpoints nuevos de solo lectura** en `/api/admin/panel`, en el paquete `api`, que leen
  por SQL como `KpisLector`. El resto sale de endpoints que ya existen.

No hay tablas nuevas ni migraciones. Las decisiones están en [research.md](research.md).

## Technical Context

**Language/Version**: TypeScript 6 sobre Angular 22.1.6 (zoneless, con signals) en la consola, y
Java 25 sobre Spring Boot 4.1.1 con Spring Modulith en el backend.

**Primary Dependencies**:
- **Nuevas**: `@angular/aria` y `@angular/cdk`, en la línea 22.1, con licencia MIT. Las aprobó el
  dueño, y se instalan en la tarea 1 tras confirmar la versión y el tamaño.
- **Se reutilizan**: Geist, el componente `app-icono`, `core/apariencia`, `SettingsStore`,
  `JdbcClient` e `IndiceContactos`.
- **No se añade**: Tailwind, ni ninguna librería de gráficos o de componentes con estilo propio.

**Storage**: sin cambios. Se leen tablas existentes: `interesado`, `asistente`, `conversacion`,
`mensaje`, `consentimiento`, `escaneo`, `campana`, `bot_recorrido` y `evento`.

**Testing**:
- Vitest para cada componente nuevo, incluidos los gráficos (sus tablas y los casos sin datos), el
  armazón y la búsqueda.
- JUnit con H2 y MockMvc para los 7 endpoints: los periodos, las variaciones nulas y la búsqueda por
  dígitos y por correo.
- `EstructuraModulithTest` y los flujos de Maestro `00` a `05`.

**Target Platform**: navegador de escritorio, a 1366 px de ancho o más. Hasta 900 px se admite sin
romperse. Se despliega en la EC2 de siempre, con la consola dentro de la imagen de Spring.

**Project Type**: aplicación web: consola Angular y backend Spring en el mismo monorepo.

**Performance Goals**:
- Inicio completo en menos de 2 segundos (SC-009), con cada bloque cargando por separado.
- Búsqueda con resultados en menos de 500 ms con unos miles de contactos.
- Nada de JavaScript inicial por encima del presupuesto actual de la build.

**Constraints**:
- Las reglas de 40+ (FR-031) y el tema oscuro (FR-032).
- Ningún dato inventado (FR-033).
- El escáner y el login funcionan igual (FR-034).
- Ninguna ruta cambia.
- Cada parte se entrega sola (FR-035).

**Scale/Scope**: una persona usando la consola, 27 rutas, decenas de eventos al año y miles de
contactos.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio | Antes del diseño | Después del diseño |
|---|---|---|
| I. Consentimiento previo | No aplica: no se envía nada nuevo | Igual |
| II. Baja irreversible | No aplica | Igual |
| III. Cero datos personales en el QR | No aplica | Igual |
| **IV. La puerta funciona sin internet** | ⚠️ El escáner está en la consola | ✅ Solo cambian su acceso y su marco. La lógica y las pantallas de resultado no se tocan (R7) |
| **V. El CRM es la fuente de verdad** | ✅ Nada inventado | ✅ Cada número sale del servidor, con las mismas reglas que el detalle (R4) |
| **VI. No romper producción** | ✅ | ✅ Sin migraciones. Los endpoints son de solo lectura y van bajo `/api/admin*`, con `basic_auth`. Ninguna ruta cambia |
| VII. La IA propone, una persona decide | No aplica | Igual |
| **Stack** | ✅ | ✅ Las dependencias nuevas son de Angular, con licencia MIT |
| **OpenAPI** | ⚠️ Endpoints nuevos | ✅ `contracts/panel-api.yaml` se fusiona en `contracts/openapi-crm.yaml` en el mismo cambio. La deuda anterior queda anotada (R6) |
| Auditoría | No aplica: todo es lectura | Igual |
| **Un dueño por paquete** | ⚠️ El estado del canal vive en `whatsapp/`, que es de Edson | ✅ Se lee de la configuración, sin importar nada de `whatsapp/` (R4) |
| **Pruebas antes de publicar** | ✅ `ng test` y `./mvnw verify` | ✅ En cada parte |

**Resultado**: pasa, sin violaciones.

Hay dos desajustes en la constitución, para un PATCH aparte:
- dice Java 21, y el `pom.xml` usa Java 25;
- su reparto P1–P4 ya no es el del equipo.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/004-rediseno-panel-crm/
├── spec.md
├── plan.md              # Este archivo
├── research.md          # Fase 0: R1–R7
├── data-model.md        # Fase 1: vistas, sin tablas nuevas
├── quickstart.md        # Fase 1: validación de punta a punta
├── contracts/
│   └── panel-api.yaml   # 7 rutas → contracts/openapi-crm.yaml
├── checklists/requirements.md
└── tasks.md             # Fase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
crm-ui/src/
├── styles.scss                       # tokens nuevos: lateral marino, acento azul, tarjetas
└── app/
    ├── app.html · app.ts · app.scss  # armazón: lateral, barra superior, «Canales conectados»
    ├── core/
    │   ├── navegacion/navegacion.ts  # grupos del flujo de campaña y «Próximamente»
    │   ├── apariencia/apariencia.ts  # acento por defecto: azul
    │   └── panel/panel.service.ts    # cliente de /api/admin/panel/*
    ├── shared/ui/                    # componentes propios: tarjeta, indicador, etiqueta, pestañas,
    │                                 # avatar, estado vacío, próximamente, buscador
    ├── shared/graficos/              # donut, línea y barras en SVG, con tabla accesible
    └── features/
        ├── inicio/                   # Inicio rediseñado
        ├── conversations/            # bandeja de 3 columnas
        ├── login/                    # aspecto nuevo, misma lógica
        └── …                         # el resto, una por una (historia 5)

src/main/java/com/renaser/crm/renaser_crm/api/
├── PanelAdminController.java         # /api/admin/panel/* (con gestion-eventos, como los demás admin)
├── PanelLector.java                  # SQL de solo lectura, patrón KpisLector
└── dto/Panel*.java                   # vistas de data-model.md

src/test/java/com/renaser/crm/renaser_crm/api/PanelAdminIT.java

contracts/openapi-crm.yaml            # + las 7 rutas del panel
```

**Structure Decision**: es el monorepo tal como está. En el frontend, los componentes reutilizables
van en `shared/ui` y `shared/graficos`, y cada pantalla en su `features/`. En el backend, todo va en
el paquete `api`, que es donde ya leen los demás lectores.

## Complexity Tracking

No hay violaciones que justificar.
