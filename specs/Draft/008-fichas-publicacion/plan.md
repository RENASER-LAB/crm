# Implementation Plan: Ficha de cada publicación en Redes sociales

**Branch**: `008-fichas-publicacion` | **Date**: 2026-10-12 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/008-fichas-publicacion/spec.md`

## Summary

En la pestaña Contenido de «Redes sociales», tocar una publicación abre su **ficha** en un panel a
la derecha, con lo que Meta da para esa publicación. Además, la sección **suma las páginas de
Facebook**: salen en el selector junto a las cuentas de Instagram, Contenido enseña sus
publicaciones, cada una con su ficha, y **Resumen enseña el resumen de la página** (añadido por el
dueño el 12/10, tercera ronda).

**Enfoque técnico**:

- **Primero, el sondeo con la clave real** (research R0): dieciséis comprobaciones, todas GET, antes
  de escribir el código que interpreta esas respuestas. Nada se da por supuesto.
- **El backend crece dentro del módulo `redes`** de la 006:
  - `ClienteGraphMeta`, sacado de `LectorInstagramMeta`, es **el único sitio que habla con Meta y
    solo hace GET**, y una prueba de ArchUnit lo vigila (R1 y R3);
  - `LectorInstagram` gana `ficha()`, y un puerto nuevo, `LectorFacebook`, lee páginas,
    publicaciones, fichas y el resumen de cada página, cada uno con su real y su falso (R2);
  - las cifras se piden **por grupos**, para que lo que Meta no da sea «No disponible» por cifra y
    nunca un 0 (R6, R9 y R12);
  - la caché de 10 minutos de la 006 se amplía, y la última copia buena de las fichas, las páginas y
    sus resúmenes va a una **tabla nueva, `redes_copia_detalle` (V28, provisional)** (R4 y R8).
- **La consola**: un panel no modal con la ficha, que devuelve el foco a la fila; el selector
  agrupado por red; Contenido y Resumen de una página, con los gráficos que ya hizo la 006 (R10 y
  R12).

## Technical Context

**Language/Version**: Java 25 (Spring Boot 4.1, Spring Modulith 2.1.1); TypeScript con Angular 22.1
zoneless y signals.

**Primary Dependencies**: las del proyecto, sin ninguna nueva. `RestClient`, Jackson 3 e hilos
virtuales en el backend; ArchUnit 1.4.2 ya llega al classpath por `spring-modulith-core`
(comprobado con `dependency:tree`, ámbito `runtime`, visible en las pruebas). En la consola,
`shared/graficos/*`, `shared/ui/indicador.ts`, `shared/ui/pestanas.ts` y `shared/numeros.ts`.

**Storage**: PostgreSQL con Flyway. Una migración aditiva crea `redes_copia_detalle`. **Número
provisional `V28`; se renumera al fusionar** (research R4).

**Testing**:
- JUnit 5: `PruebaDeIntegracion` (H2), MockMvc, `MockRestServiceServer` para Meta,
  `OutputCaptureExtension` para buscar las claves en la salida y ArchUnit para la regla de solo GET;
- Vitest sobre jsdom en la consola;
- Maestro web: un flujo nuevo con los lectores falsos.

**Target Platform**: EC2 con Docker Compose. Llama a `graph.facebook.com` v26.0 desde el contenedor
de la aplicación, como la 006.

**Project Type**: aplicación web, con backend y consola SPA. No toca `agent-service/` ni
`whatsapp/`.

**Performance Goals**:
- ficha: menos de 2 s con caché y menos de 10 s sin ella (SC-003), con unas 9 llamadas, 5 a la vez;
- resumen de una página: menos de 2 s con caché y menos de 30 s sin ella (SC-011), con unas 7;
- Contenido de una página: 25 publicaciones con 5 a la vez, como el de Instagram.

**Constraints**:
- **Solo GET a Meta** (FR-024). La clave nueva puede publicar; el CRM no lo hace nunca (R1).
- **La clave de Meta y las de página** nunca en una respuesta, un error, un registro, una copia ni
  una URL (salvo `input_token` de `debug_token`, como en la 006) (FR-025, SC-006).
- **Ninguna cifra inventada**: un valor o un motivo (FR-005). Ninguna suma de personas distintas
  (FR-029). Ninguna métrica retirada (FR-033, SC-010).
- **Reglas de 40+**: 16 px de base, 14 de mínimo, contraste 7:1 del texto secundario, controles de
  40/44 px, todo con el teclado (FR-009).
- **La migración es aditiva**, va tras un respaldo y no se despliega el día de un evento.

**Scale/Scope**:
- 2–3 cuentas de Instagram y unas pocas páginas; decenas de fichas abiertas al día;
- backend: 1 puerto nuevo, 1 operación nueva, 5 rutas nuevas y 1 ampliada, 1 tabla;
- consola: 1 panel, 2 fichas, 1 vista previa, 1 tabla de Contenido para páginas y 1 resumen de
  página.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

Rige la constitución 1.0.1.

| Principio | Antes del diseño | Después del diseño |
|---|---|---|
| **I. Consentimiento previo** | No aplica: no se envía ningún mensaje | Igual |
| **II. Baja irreversible** | No aplica | Igual |
| **III. Cero datos personales en el QR** | No aplica | Igual |
| **IV. La puerta funciona sin internet** | No aplica | Igual |
| **V. El CRM es la fuente de verdad** | ✅ Lo de Meta se muestra tal cual; lo que no da, «No disponible» con su motivo (FR-005) | ✅ `Cifra` lleva valor **o** motivo; los espectadores no se suman (R12); el aviso de 48 h se calcula, no se inventa |
| **VI. No romper producción** | ⚠️ Un puerto externo nuevo (Facebook), una migración y una refactorización del lector de la 006 | ✅ `LectorFacebookFalso` activo en `dev` (R2). La migración es aditiva (tabla nueva, `redes_copia` intacta), con respaldo previo y número fijado al fusionar (R4). La refactorización de R3 no cambia el comportamiento y la vigila `LectorInstagramMetaTest` sin cambios. `/api/intake` no se toca. Sin clave, arranca igual |
| **VII. La IA propone, una persona decide** | ✅ No hay IA. Nada se publica en Meta (FR-024) | ✅ Solo GET por construcción y por prueba (R1). ⚠️ La clave nueva tiene permisos de publicar: el CRM no los usa, pero tenerlos es una decisión del dueño (pregunta 1) |
| **Stack** | ✅ Java, Spring y Angular | ✅ Sin dependencias nuevas: ArchUnit ya está en el classpath |
| **UUIDv7, OpenAPI, auditoría y español** | ✅ | ✅ Sin ids nuevos (la clave de la tabla es texto). Las 5 rutas nuevas y la ampliación de `/estado` se fusionan en `contracts/openapi-crm.yaml` en su tarea. **Auditoría**: no aplica, porque todo es lectura y no toca asistentes, eventos ni campañas |
| **Un dueño por paquete** | ✅ `redes/` y `crm-ui/src/app/features/redes/` son del frente de CRM (Andy). No se toca `whatsapp/` ni `agent-service/` | Igual |
| **Pruebas antes de publicar** | ✅ | ✅ En [quickstart.md](quickstart.md) |

**Resultado**: pasa, sin violaciones que justificar. Para implementar y desplegar quedan cuatro
condiciones:

1. **Hacer el sondeo con la clave real** (fase 1 de tasks.md) antes de las tareas que interpretan
   esas respuestas.
2. **Hacer un respaldo de la base antes de desplegar la migración.**
3. **Renumerar `V28` al fusionar**, coordinado con la 005 (V24–V25), la 007 (V27) y `new-chatbot`
   (V20–V26).
4. **El dueño pone la clave nueva en `RENASER_REDES_META_TOKEN`.** Es un secreto: nunca va al
   repositorio ni al chat.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/008-fichas-publicacion/
├── spec.md                 # Especificación, con las tres rondas del dueño
├── plan.md                 # Este archivo
├── research.md             # Fase 0: R0 (sondeo, V1–V16) y R1–R13
├── data-model.md           # Fase 1: redes_copia_detalle y los tipos de Meta
├── quickstart.md           # Fase 1: sondeo, pruebas y recorrido
├── contracts/
│   └── redes-fichas-api.yaml   # 5 rutas nuevas y /estado ampliado → contracts/openapi-crm.yaml
├── checklists/
│   └── requirements.md     # Calidad de la especificación
└── tasks.md                # Fase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
src/main/java/com/renaser/crm/renaser_crm/redes/
├── aplicacion/
│   ├── LectorInstagram.java          # + ficha(igId, mediaId); EstadoClave + permisos
│   ├── LectorFacebook.java           # nuevo: páginas, publicaciones, ficha y resumen de página
│   ├── FichaPublicacion.java         # Cifra, Motivo, Desglose, Medio, FichaInstagram, FichaFacebook
│   ├── ResumenPagina.java            # el resumen de una página (R12)
│   ├── PermisosFacebook.java         # los que se comprueban (R5)
│   ├── MetricasRetiradas.java        # la lista del anexo (SC-010)
│   ├── PublicacionNoExiste.java      # 404, no es FalloMeta (R7)
│   ├── FichasDePublicacion.java      # valida y arma las fichas
│   ├── PaginasDeFacebook.java        # páginas filtradas por permisos y sus publicaciones
│   ├── ResumenesDePagina.java        # periodos, sumas y espectadores (R12)
│   └── CacheRedes.java               # + claves nuevas, tabla por clave, ficha parcial (R8)
├── dominio/
│   └── CopiaDetalle.java, CopiaDetalleRepository.java     # redes_copia_detalle
├── infraestructura/
│   ├── ClienteGraphMeta.java         # nuevo: el único GET a Meta (R3)
│   ├── LectorInstagramMeta.java      # usa ClienteGraphMeta; + ficha
│   ├── LectorInstagramFalso.java     # + fichas
│   ├── LectorFacebookMeta.java       # nuevo
│   ├── LectorFacebookFalso.java      # nuevo: dos páginas ficticias
│   └── RedesConfig.java              # + los de Facebook por renaser.redes.modo
└── web/
    ├── RedesAdminController.java     # + 5 rutas; /estado ampliado
    └── ManejadorRedes.java           # + PUBLICACION_NO_EXISTE

src/main/resources/db/migration/V26__redes_copia_detalle.sql   # número provisional (R4)

src/test/java/com/renaser/crm/renaser_crm/redes/
    ClienteGraphMetaTest, SoloLecturaMetaTest, MetricasRetiradasTest, LectorInstagramMetaFichaTest,
    LectorFacebookMetaTest, LectorFacebookFalsoTest, FichasDePublicacionTest, ResumenesDePaginaTest,
    CacheRedesTest (+), RedesAdminIT (+), ClavesNoSeFiltranIT, MigracionRedesDetalleIT

crm-ui/src/app/
├── core/redes/
│   ├── redes-api.ts                  # + tipos y llamadas nuevas
│   └── ficha.ts                      # nuevo: textos de «No disponible», tiempos, 48 h
└── features/redes/
    ├── redes-page.ts                 # selector agrupado, panel, Resumen según la red
    ├── contenido-redes.ts            # filas que abren la ficha
    ├── contenido-pagina.ts           # nuevo: Contenido de una página
    ├── ficha-publicacion.ts          # nuevo: el panel
    ├── ficha-instagram.ts, ficha-facebook.ts, vista-previa-publicacion.ts   # nuevos
    ├── resumen-pagina.ts, resumen-pagina-datos.ts                           # nuevos (R12)
    └── *.spec.ts

e2e/maestro/10-redes-ficha.yaml       # nuevo, con los lectores falsos; numerado al fusionar
contracts/openapi-crm.yaml            # se amplía en la misma tarea que cada ruta
```

**Structure Decision**: todo dentro del módulo `redes` y de `features/redes`, como la 006. Lo único
que cambia de la 006 es la extracción de `ClienteGraphMeta` (sin cambio de comportamiento) y la
ampliación de `/estado`, que es aditiva. **Si algún día se añade una CSP**, tendrá que permitir
`img-src` de `*.fbcdn.net` y `*.cdninstagram.com` (R11).

## Preguntas abiertas para el dueño

Ninguna bloquea el plan: cada una tiene una opción por defecto, que es la que siguen las tareas.

1. **La clave con permisos de publicar.** La spec dice que la clave es de solo lectura, y la clave
   nueva traerá `instagram_content_publish`, `pages_manage_posts` y `ads_read`. ¿Se genera para el
   CRM una clave aparte, solo de lectura (otro usuario del sistema), o se acepta y se corrige el
   texto de la spec? **Por defecto**: el CRM se protege solo (solo GET, con prueba) y la spec se deja
   como está hasta que el dueño decida.
2. **¿Avisar de los permisos de más?** La consola podría decir «la clave tiene permisos de publicar
   que el CRM no usa». **Por defecto**: no se avisa; el dato va en `/estado`.
3. **¿Migración o copia solo en memoria?** FR-007 pide guardar la última ficha buena; sin tabla, se
   pierde en cada reinicio. **Decidido el 12/10: sí, la tabla nueva (V28).**
4. **Espectadores de la página en 30 días.** Meta da los de 28 días, no los de 30. ¿Se enseñan los de
   28 rotulados «últimos 28 días», o «No disponible para este periodo»? **Por defecto**: «No
   disponible» (FR-029). **Decidido el 12/10: «No disponible».**
5. **Klein Merma.** La clave nueva cubre Paraíso Renaser y Renaser Experience. ¿Se asigna también
   Klein Merma al usuario del sistema con la tarea «Estadísticas»? Si no, SC-007 se valida con otra
   página. **Resuelta por el sondeo (V2)**: Klein Merma ya sale con ANALYZE. Renaser Experience, en
   cambio, no sale en `me/accounts`.
6. **Las conversaciones de Instagram.** La lista de permisos de la clave nueva no nombra los de las
   conversaciones que usa hoy el Resumen de la 006. ¿Se añaden? Si no, ese indicador pasa a «no
   disponible» (V16 lo comprueba). **Resuelta por el sondeo (V16)**: la clave nueva conserva
   `instagram_manage_messages`.
7. **Las métricas retiradas del Resumen de Instagram** (`profile_views`, `website_clicks`, R13). ¿Se
   abre ya una tarea aparte para confirmarlas y quitarlas? **Por defecto**: no se tocan en esta spec;
   quedan escritas como excepción en `MetricasRetiradasTest`.

## Complexity Tracking

No hay violaciones de la constitución que justificar.
