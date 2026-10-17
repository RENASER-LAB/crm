# Implementation Plan: Flyers del evento desde la campaña

**Branch**: `003-flyers-de-campana` | **Date**: 2026-10-01, ampliado el 2026-10-07 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/Draft/003-flyers-de-campana/spec.md`

## Summary

Marketing genera desde cada campaña el flyer de Instagram del evento. La IA escribe solo el
contenido, con los límites, la voz y los tres ángulos del flyer de UHGO. Las fechas, horas y sedes
las pone el CRM desde los días de la campaña, y una revisión determinista bloquea cualquier versión
que mencione otras, hasta que una persona la corrija o la descarte con un motivo.

El enfoque técnico reutiliza casi todo lo que ya existe:

- la **maqueta** es la función pura de UHGO, copiada tal cual a la consola, con los colores de
  RENASER;
- el **PNG** se exporta en el navegador, con las fuentes incrustadas para que sea idéntico a la
  vista previa;
- el **redactor** es un grafo nuevo en `agent-service`, calcado de `redactar_mensaje`;
- en el backend todo vive en un subpaquete del módulo **Campañas**, para usar su almacén, sus
  detectores de fechas, sus tipos de hallazgo y su huella sin cruzar fronteras.

Lo nuevo de verdad son cuatro tablas (V20), el registro de costo de la IA y un puerto de imágenes
para el fondo opcional, apagado por defecto. Las decisiones están en [research.md](research.md).

**Ampliación del 07/10** (historias 6 y 7, R14–R19):

- **Generar** crea cuatro versiones a la vez, cada una con su ángulo y su diseño: la cuarta es otra
  de «El espejo» en el retrato (R20). El agente no cambia: son cuatro llamadas a la ruta de hoy.
- **La plantilla** gana el diseño **dorado**, como el ejemplo del dueño, el **claro** y el
  **retrato**, como los otros dos. Los tres llevan Playfair Display negrita. El retrato necesita la
  migración V22, que amplía el CHECK del diseño.
- **Rol, cupos y modalidad** se guardan en el flyer para el dorado.
- **Un chat** pide cambios de texto a un grafo nuevo de `agent-service`, `corregir_flyer`, con las
  guardas del redactor. Cada cambio aplicado es una versión nueva.
- **V21**, solo aditiva.

## Technical Context

**Language/Version**: Java 25 (Spring Boot 4.1.1 + Spring Modulith); TypeScript 6 (Angular 22.1);
Python 3.12 (agent-service).

**Primary Dependencies**: ninguna nueva en Maven. En npm, `@fontsource/instrument-serif`
(OFL-1.1, regular y cursiva), cargada desde `angular.json` igual que `@fontsource-variable/geist`,
que la consola ya usa (entrevista de T001, 01/10). Con la ampliación del 07/10 se suma
`@fontsource/playfair-display` (OFL-1.1, solo el peso 700), para el titular del diseño dorado,
aprobada por el dueño (R14). Se reutilizan el SDK de S3, RestClient, Flyway y
Jackson, y en el agente LangGraph, `langchain-deepseek` y Pydantic. La API de imágenes de OpenAI se
llama por HTTP directo, sin SDK, y solo si se enciende.

**Storage**: PostgreSQL con V20 aditiva: `flyer`, `flyer_version`, `flyer_hallazgo` y `uso_ia`,
con el JSON en `text` por H2. V21, también aditiva, añade el diseño y `desde_chat` a las versiones,
el rol, los cupos y la modalidad al flyer, y la tabla `flyer_mensaje` (R19). Las imágenes van al almacén del módulo (S3 en producción, disco en
`dev`), bajo `campanas/<campaña>/flyer/`, donde el rol de la EC2 ya tiene permiso (R7).

**Testing**: JUnit 5, AssertJ y MockMvc sobre H2 en modo PostgreSQL, más `EstructuraModulithTest`;
Vitest para la plantilla (medidas, franjas de la historia y ausencia de contacto en la imagen) y
para la exportación; pytest para los guards y los límites del redactor.

**Target Platform**: EC2 t3 con Docker Compose (app, agente, Postgres y Caddy). Caddy no cambia:
`/api/admin*` ya está detrás del `basic_auth`.

**Project Type**: aplicación web: backend, consola SPA y servicio de agente.

**Performance Goals**:
- generar las cuatro versiones en menos de 45 s, el presupuesto del agente, porque van a la vez (R15);
- responder un mensaje del chat en menos de 45 s;
- cambiar de formato o de versión en menos de 2 s, sin red, porque compone el navegador (SC-007);
- exportar el PNG en menos de 3 s;
- subir una foto de 7 MB en menos de 10 s.

**Constraints**:
- la IA nunca escribe fechas, horas ni sedes;
- la foto y el fondo son privados y nunca tienen URL pública;
- la descarga es idéntica a la vista previa, o no se descarga;
- no se despliega el día de un evento;
- V20, V21 y V22 solo se aplican después de un respaldo de la base;
- cada clic en «Generar» cuesta cuatro llamadas a la IA, y cada cambio pedido por chat, una más.

**Scale/Scope**: decenas de eventos al año, de 1 a 7 campañas por evento, entre 15 y 60 versiones
por flyer desde la ampliación del 07/10 (tres por generación, más las del chat y las escritas a
mano), una foto de hasta 7 MB por campaña y un solo usuario de consola. A esa escala el historial
no necesita paginación.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio | Antes del diseño | Después del diseño |
|---|---|---|
| **I. Consentimiento previo** | No aplica: el flyer no envía mensajes | Igual |
| **II. Baja irreversible** | No aplica | Igual |
| **III. Cero datos personales en el QR** | El flyer no lleva QR (FR-029) | Igual |
| **IV. La puerta funciona sin internet** | No aplica | Igual |
| **V. El CRM es la fuente de verdad** | ✅ Fechas, horas y sedes salen de la campaña (FR-003) | ✅ El servidor formatea las filas (R4) y los detectores bloquean cualquier otra (R6) |
| **VI. No romper producción** | ⚠️ V20 exige un respaldo previo y **hoy no hay respaldo automático** | ✅ V20 es aditiva; `/api/intake` no se toca; los tres puertos externos tienen falso en `dev`. El respaldo queda como **tarea previa obligatoria** |
| **VII. La IA propone, una persona decide** | ✅ Nada se publica; los hallazgos bloquean | ✅ Descarte con motivo auditado (R6); sin agente, aviso visible y redacción a mano (FR-016). En la ampliación, el chat solo aplica lo que la persona pide, sobre la versión que elige, con los mismos hallazgos y bloqueos; que su versión entre en uso si sale limpia lo decidió el dueño (07/10), igual que en la corrección a mano. Nada se publica |
| **Stack** | ⚠️ El fondo usa un proveedor de imágenes fuera del stack declarado | ✅ Justificado en Complexity Tracking: opcional, apagado por defecto y detrás de un puerto |
| **UUIDv7, OpenAPI, auditoría y español** | ✅ | ✅ `shared/Uuid7`; los contratos se fusionan en `contracts/openapi-*.yaml` en el mismo cambio; `AuditoriaService` con 12 acciones nuevas |
| **Un dueño por paquete** | ⚠️ El grafo nuevo vive en `agent-service`, que ahora es del frente de chatbots | ✅ El grafo es independiente del bot; el PR lo revisa Kuchao (R5). Lo mismo para `corregir_flyer` (R17) |
| **Pruebas antes de publicar** | ✅ `./mvnw verify`, `ng test` y `uv run pytest` | ✅ La guía de [quickstart.md](quickstart.md) los incluye |

**Resultado**: pasa. Quedan dos condiciones para implementar, y ninguna es una violación:

1. **Hacer un respaldo de la base antes de desplegar V20, V21 y V22.** El traspaso del 01/10 ya avisa
   de que V18 y V19 se aplicaron sin respaldo.
2. **Que Kuchao revise los grafos de `agent-service`**: `redactar_flyer` y `corregir_flyer`.

La ampliación del 07/10 pasa el mismo control: V21 es aditiva y no cambia ninguna restricción
(R19); el chat tiene falso en `dev`, como el redactor; y no añade proveedores.

Además hay dos desajustes en la propia constitución, para corregir con un PATCH aparte (R13): dice
Java 21 y el `pom.xml` usa Java 25, y su reparto P1–P4 ya no es el del equipo.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/003-flyers-de-campana/
├── spec.md                       # Especificación (/speckit-specify)
├── plan.md                       # Este archivo
├── research.md                   # Fase 0: 13 decisiones, y R14–R19 de la ampliación del 07/10
├── data-model.md                 # Fase 1: V20, V21 y estados
├── quickstart.md                 # Fase 1: validación de punta a punta
├── contracts/
│   ├── flyers-api.yaml           # 15 rutas bajo /api/admin → contracts/openapi-crm.yaml
│   ├── agent-redactar-flyer.yaml # POST /agent/redactar-flyer → contracts/openapi-agent.yaml
│   └── agent-corregir-flyer.yaml # POST /agent/corregir-flyer (ampliación) → contracts/openapi-agent.yaml
├── checklists/
│   └── requirements.md           # Calidad de la especificación: 16 de 16
└── tasks.md                      # Fase 2 (/speckit-tasks; no lo crea este comando)
```

### Source Code (repository root)

```text
src/main/java/com/renaser/crm/renaser_crm/
├── campanas/
│   ├── flyer/
│   │   ├── dominio/              # Flyer, VersionFlyer, HallazgoFlyer, UsoIa y sus repositorios
│   │   ├── aplicacion/           # GeneracionFlyer, CorreccionFlyer, VersionesFlyer, AjustesFlyer,
│   │   │                         # RevisionFlyer, RevisionDeNuevo, DatosDelFlyer, ContenidoFlyer,
│   │   │                         # ConsultaFlyer, DescarteHallazgoFlyer, FotoFlyer, FondoFlyer,
│   │   │                         # CostoIa, DescargasFlyer y sus excepciones;
│   │   │                         # RedactorFlyer y GeneradorFondos (puertos, como RevisorIa);
│   │   │                         # ampliación: ChatFlyer, DetallesFlyer y el puerto CorrectorFlyer
│   │   └── infraestructura/      # RedactorFlyerHttp + RedactorFlyerFalso (por renaser.agente.modo);
│   │                             # CorrectorFlyerHttp + CorrectorFlyerFalso (ampliación);
│   │                             # GeneradorFondosOpenAi + Falso + Apagado (por fondos-ia y el
│   │                             # modo); FlyersConfig
│   ├── web/FlyerAdminController.java
│   ├── revision/                 # DetectorFechas y DatosEvento: se reutilizan, no se tocan
│   ├── infraestructura/          # AlmacenLandings: se reutiliza bajo campanas/<campaña>/flyer/
│   ├── dominio/Hallazgo.java     # + el tipo CONTACTO_EN_IMAGEN
│   └── CampanasProperties.java   # + record Flyers (fondos-ia, precios, marca, redaccion, fondos)
├── shared/
│   ├── FormatoParaPersonas.java  # extraído de ParametrosPlantilla (horaLegible y FECHA_LARGA)
│   └── audit/Acciones.java       # + 12 acciones FLYER_* (FLYER_PONENTE, con T032)
└── scheduling/application/ParametrosPlantilla.java  # pasa a usar FormatoParaPersonas

src/main/resources/
├── db/migration/V20__flyers.sql
├── db/migration/V21__flyers_disenos_y_chat.sql   # ampliación, solo aditiva
└── application.yaml              # multipart: 8MB por archivo, 9MB por petición

src/test/java/com/renaser/crm/renaser_crm/campanas/flyer/
├── FlyerAdminIT.java             # contrato de las 13 rutas, idempotencia y 409/413/415/422
├── RevisionFlyerTest.java        # fechas, horas, sedes y contacto en el texto
├── DatosDelFlyerTest.java        # formato, varios días y diasNoCaben
└── FotoFlyerTest.java            # tipo por los primeros bytes y límite de 7 MB

agent-service/
├── src/event_agent/agents/redactar_flyer/   # prompts.py, redactor.py, guards.py, graph.py
├── src/event_agent/agents/corregir_flyer/   # ampliación: prompts.py, corrector.py, graph.py
├── src/event_agent/api/routes.py            # + POST /agent/redactar-flyer y /agent/corregir-flyer
├── tests/test_redactar_flyer.py             # límites, guards y acortado del titular
└── tests/test_corregir_flyer.py             # tipo de respuesta, guards y lo que no se permite

crm-ui/
├── angular.json                  # + @fontsource/instrument-serif (400 y 400-italic)
│                                 # + @fontsource/playfair-display (700), ampliación
└── src/app/features/campanas/flyer/
    ├── plantilla.ts              # armarFlyer de UHGO, con la paleta como parámetro;
    │                             # ampliación: el diseño (editorial, dorado, claro y retrato)
    ├── paleta.ts                 # los colores de RENASER, y PALETAS por diseño
    ├── exportar-png.ts           # fuentes e imágenes incrustadas, canvas y PNG
    ├── flyer.service.ts          # cliente de /api/admin/campanas/{id}/flyer
    ├── panel-flyer.ts            # ángulos, vista previa, formatos y descarga
    ├── historial-flyer.ts        # versiones, valoración y versión en uso
    ├── editor-contenido.ts       # corrección a mano con los límites a la vista
    ├── foto-flyer.ts             # subida y encuadre (el fondo fue a fondo-flyer.ts, T044)
    ├── miniaturas-flyer.ts       # ampliación: las cuatro nuevas para elegir
    ├── chat-flyer.ts             # ampliación: pedir cambios al agente
    └── *.spec.ts                 # Vitest

contracts/openapi-crm.yaml, contracts/openapi-agent.yaml   # se amplían en el mismo cambio
```

**Structure Decision**: aplicación web en el monorepo tal como está: backend Spring en `src/`,
consola Angular en `crm-ui/` y agente en `agent-service/`. El flyer entra como subpaquete del
módulo Campañas (R1) y como carpeta dentro de la funcionalidad de campañas de la consola (R12). No
hay proyecto, módulo ni servicio nuevo.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|
| Un proveedor de imágenes (OpenAI) fuera del stack declarado | FR-020 pide un fondo sintético opcional, y DeepSeek no genera imágenes | Quitar el fondo contradiría la especificación (historia 5). El riesgo queda acotado: va apagado por defecto, detrás de un puerto con falso en `dev`, la escena no lleva datos personales y el flyer funciona igual sin él (FR-019 y FR-022) |
