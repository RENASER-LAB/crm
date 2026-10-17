---

description: "Tareas de implementación: Redes sociales en el CRM"
---

# Tasks: Redes sociales en el CRM

**Input**: los documentos de diseño de `/specs/Draft/006-redes-sociales/`.

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts), [quickstart.md](quickstart.md)

**Tests**: se escriben **junto a cada pieza, en la misma tarea**, porque la constitución no deja
publicar si falla `./mvnw verify` o `ng test`.

**Organization**: una fase por historia, de P1 a P3. **Con las historias 1 y 2 el equipo ya puede
dejar el tablero aparte.**

## Format: `[ID] [P?] [Story] Description`

- **[P]**: se puede hacer en paralelo, porque toca otro archivo y no depende de ninguna tarea
  pendiente.
- **[Story]**: la historia a la que pertenece, de US1 a US5.

## Rutas

| Abreviatura | Ruta |
|---|---|
| `J/` | `src/main/java/com/renaser/crm/renaser_crm/` |
| `T/` | `src/test/java/com/renaser/crm/renaser_crm/` |
| `UI/` | `crm-ui/src/app/` |
| `TAB/` | `/home/reanserlablinux/Documentos/Github/renaser-command-center/`, el tablero de partida, que solo se lee |

**Reglas que valen para todas las tareas:**

- **Contrato**: cada ruta nueva se fusiona en `contracts/openapi-crm.yaml` en la misma tarea que la
  crea, desde [contracts/redes-api.yaml](contracts/redes-api.yaml).
- **La clave de Meta nunca va a un archivo del repositorio, a una prueba, a un registro ni al chat.**
  Las pruebas usan una clave inventada, como `CLAVE-DE-PRUEBA-123`.
- **Lo que no se toca**: `whatsapp/` (de Edson), `agent-service/` y `deploy/actualizar-desde-ecr.sh`.
- **Tareas sin [P] entre sí**: las que tocan `J/redes/web/RedesAdminController.java` o
  `UI/features/redes/redes-page.ts`, porque comparten archivo.

## Plan con estimaciones (10/10)

Son horas de trabajo efectivo por tarea: entrevista, código, pruebas y revisión. Están calculadas con
el ritmo de la 003.

| Fase | Tareas | Finalidad | Tiempo |
|---|---|---|---|
| 1. Setup | T001 | Registrar cuántas pruebas pasan hoy | 0,5 h |
| 2. Foundational | T002–T006 | Módulo, configuración, migración, menú y ruta, formato y tarjeta de indicador | 6 h |
| 3. US1 Resumen | T007–T019 | Leer de Meta (real y falso), caché con copia, rutas, gráficos y la pestaña Resumen | 25 h |
| 4. US2 Contenido | T020–T021 | La tabla de publicaciones y el e2e | 3 h |
| 5. US3 Pipeline | T022–T027 | Las ideas en el CRM, con auditoría, sus rutas y la pestaña | 11 h |
| 6. US4 Calendario | T028 | Semana y mes, con fechas reales | 4 h |
| 7. US5 Generador | T029–T031 | Plantillas, guardar como idea y revisión visual | 4,5 h |
| 8. Polish | T032–T035 | 40+ y teclado, documentación, todas las pruebas y `quickstart.md` | 5 h |
| 9. Despliegue | T036–T040 | Número de la migración, respaldo, clave en producción, PR y comprobación | 2,5 h |

**Total: unas 61 h**, entre 9 y 10 jornadas. Las historias 1 y 2 están hacia la hora 35.

---

## Phase 1: Setup

- [X] T001 **Registrar las pruebas de partida** en `006-redes-sociales`:
  - correr `DATABASE_URL='jdbc:postgresql://localhost:1/nada' ./mvnw -q verify` y
    `cd crm-ui && npx ng test --watch=false`;
  - contar solo los informes de esta ejecución;
  - anotar los totales aquí.

  Si algo falla, se para y se avisa al dueño.

  **Hecho el 10/10**, sobre `main` en `a659f32`:
  - **Backend**: 781 pruebas, sin fallos y con 38 saltadas (las de Postgres, que el CI tampoco
    corre).
  - **Consola**: 597 pruebas en 69 archivos, todas en verde.

  **Hay que usar `./mvnw clean verify` al cambiar de rama.** La primera vez falló con 53 errores por
  clases de los flyers que quedaban en `target/`, de las ramas 003 y 005.

---

## Phase 2: Foundational

**Purpose**: lo que necesitan todas las historias.

**⚠️ CRITICAL**: ninguna historia empieza sin esta fase.

- [X] T002 **El módulo `redes` y su configuración** (research R1 y R2). **Hecho el 10/10**:
  `RedesPropertiesTest` tiene 3 pruebas (los valores por defecto, el enlace de los nombres de
  `application.yaml` y que la clave no sale en `toString`), y siguen en verde `EstructuraModulithTest`
  y `RenaserCrmApplicationTests`. En `compose.yaml` y `env.ejemplo` las variables van vacías, con
  `fake` por defecto. Lo que pedía la tarea:
  - **El módulo**: `J/redes/package-info.java`, con `@ApplicationModule(displayName = "Redes sociales")`
    y su javadoc: «Lee de Meta las cuentas de Instagram, sin escribir nunca en ellas; guarda la copia
    y las ideas en sus tablas».
  - **La configuración**: `J/redes/RedesProperties.java`, un record
    `@ConfigurationProperties("renaser.redes")` con `modo` (`fake` por defecto) y
    `meta { token, graphVersion = "v26.0", cuentaPorDefecto, connectTimeoutMs = 3000,
    readTimeoutMs = 10000 }`, con sus valores por defecto en el constructor compacto, como
    `CampanasProperties`. Su `toString` no muestra la clave.
  - **`application.yaml`**: `renaser.redes.*` con `${RENASER_REDES_MODO:fake}`,
    `${RENASER_REDES_META_TOKEN:}`, `${RENASER_REDES_META_GRAPH_VERSION:v26.0}` y
    `${RENASER_REDES_IG_POR_DEFECTO:}`.
  - **`application-dev.yaml`**: `renaser.redes.modo: fake`.
  - **`deploy/compose.yaml`**: las cuatro variables con `${…:-}`, y un comentario de que es otra app
    de Meta y no la de WhatsApp.
  - **`deploy/env.ejemplo`**: las mismas, vacías.
  - **Prueba**: `T/redes/RedesPropertiesTest.java`, con los valores por defecto y que `toString` no
    muestra la clave.
  - `EstructuraModulithTest` sigue en verde.
- [X] T003 **La migración `src/main/resources/db/migration/V30__redes_sociales.sql`** (el número es
  provisional; T036 lo fija), solo aditiva y según [data-model.md](data-model.md).

  **Hecho el 10/10**, probado solo contra H2 y con el backend local parado, así que la base de
  desarrollo no la tiene aplicada:
  - `MigracionRedesIT` tiene 8 pruebas: la idea mínima en IDEA, el título, las tres listas, el guion
    de 4000, campaña con evento y las FK, `id_peticion` único, quitar con quién y los actores, y las
    claves de la copia;
  - las 792 pruebas del backend siguen en verde (las 781 de T001, más 3 y 8).

  Lo que pedía la tarea:
  - **`crm.redes_copia`**: `clave text PK`, `datos text NOT NULL` y `generado_en timestamptz NOT NULL`,
    con `CHECK (clave = 'cuentas' OR clave LIKE 'resumen:%')`.
  - **`crm.idea_contenido`**: `id uuid PK`, `titulo text NOT NULL`, `formato text NOT NULL`,
    `objetivo text NOT NULL`, `etapa text NOT NULL DEFAULT 'IDEA'`, `guion text NULL`,
    `publicar_en timestamptz NULL`, `evento_id uuid NULL REFERENCES crm.evento(id)`,
    `campana_id uuid NULL REFERENCES crm.campana(id)`, `id_peticion uuid NOT NULL UNIQUE`,
    `quitada_en timestamptz NULL`, `quitada_por text NULL`, `creado_en` y `actualizado_en
    timestamptz NOT NULL`, y `creado_por` y `actualizado_por text NOT NULL`.
  - **Los CHECK de `idea_contenido`**:
    - `char_length(titulo) BETWEEN 1 AND 200`;
    - `formato IN ('REEL','CARRUSEL','HISTORIA','ANUNCIO')`;
    - `objetivo IN ('AGENDA','DM_PALABRA_CLAVE','REGISTRO','VENTA','PERFIL')`;
    - `etapa IN ('IDEA','GUION','GRABADO','PROGRAMADO')`;
    - `guion IS NULL OR char_length(guion) <= 4000`;
    - `campana_id IS NULL OR evento_id IS NOT NULL`;
    - `quitada_en IS NULL OR quitada_por IS NOT NULL`;
    - los actores de 60 caracteres como máximo.
  - **Índices**: `(quitada_en, etapa)` y `(quitada_en, publicar_en)`.
  - **Pruebas**: añadir las dos tablas a `T/PruebaDeIntegracion.java` (`TABLAS`), y crear
    `T/redes/MigracionRedesIT.java` con cada CHECK, las FK y el UNIQUE.

  **Aviso**: devtools aplica esta migración sola en la base local al reiniciar. No se edita después
  de aplicarla.
- [X] T004 [P] **El menú y la ruta** (research R9). **Hecho el 10/10**:
  - «Redes sociales» está en Resultados, con `/redes` y el armazón de la página;
  - pasan 32 pruebas del menú, de la aplicación y de la página, 3 de ellas nuevas en
    `redes-page.spec.ts`;
  - solo se formatearon los archivos nuevos, porque los demás ya estaban sin Prettier en `main`;
  - la revisión en el navegador queda para T019, porque arrancar el backend `dev` aplicaría V30 en
    la base local.

  Lo que pedía la tarea:
  - **El menú**: en `UI/core/navegacion/navegacion.ts`, se quita `{ etiqueta: 'Redes sociales',
    icono: 'redes' }` de `PROXIMAMENTE` y se añade `{ ruta: '/redes', etiqueta: 'Redes sociales',
    icono: 'redes' }` al grupo `resultados`, detrás de Métricas.
  - **La ruta**: `/redes` en `UI/app.routes.ts`, con `canActivate: [conSesion]`, `loadComponent`
    hacia `UI/features/redes/redes-page.ts` y su comentario.
  - **La página**: el esqueleto de `redes-page.ts`, con el encabezado y las cinco pestañas de
    `UI/shared/ui/pestanas.ts` (Resumen, Contenido, Pipeline, Calendario y Generador) vacías. La
    pestaña elegida se recuerda en `localStorage` con `try/catch` (FR-002).
  - **Pruebas que se actualizan**: `UI/core/navegacion/navegacion.spec.ts` (`:19-25` y `:38-44`),
    `UI/app.spec.ts` (`:117-128`) y `UI/shared/menu-movil.spec.ts` (`:82-93`).
  - **Prueba nueva**: `redes-page.spec.ts`, con las pestañas y que la elegida se recuerda.
- [X] T005 [P] **`UI/core/redes/formato.ts`** con su spec (research R8). **Hecho el 10/10**:
  - 9 pruebas, entre ellas una que comprueba que las 23:30 de Lima siguen siendo el mismo día aunque
    en UTC ya sea el siguiente;
  - la variación devuelve `{direccion, texto}` sin signo, porque el signo lo da la flecha, como en
    Inicio.

  Lo que pedía la tarea:
  - `fechaLima(iso)`, `fechaHoraLima(iso)` y `diaLima(iso)` (`YYYY-MM-DD` en Lima), con
    `Intl.DateTimeFormat('es-PE', { timeZone: 'America/Lima' })`;
  - `variacionEnPuntos(actual, anterior)`, que da «+1.2 pp», «= periodo ant.» o null;
  - `variacionRelativa(actual, anterior)`, que da «+12%», «nuevo» si antes era 0, «= periodo
    ant.» o null, con las reglas de `TAB/web/index.html:399-410`;
  - reutiliza `UI/shared/numeros.ts`;
  - **pruebas**: cada caso, también el cambio de día en Lima frente a UTC.
- [X] T006 [P] **`UI/shared/ui/indicador.ts`** con su spec (research R6). **Hecho el 10/10**:
  - 5 pruebas: valor, variación con flecha y «Sube»/«Baja», sin variación, no disponible y cargando;
  - la consola pasa de 597 a 614 pruebas en verde.

  Es la tarjeta de indicador
  sacada del patrón de `UI/features/inicio/inicio-page.ts:83-113`:
  - **Entradas**: `etiqueta`, `valor`, `detalle`, `variacion` (texto y dirección `sube`, `baja` o
    `igual`, o null), `tono` (1–6) y `noDisponible`.
  - **Aspecto**: la flecha con «Sube» o «Baja» para lectores de pantalla, y los tokens
    `--tono-n-*`.
  - **Inicio no se toca**.
  - **Pruebas**: el valor, la variación, «No disponible» y la accesibilidad.

**Checkpoint**: «Redes sociales» está en el menú con sus pestañas vacías, y las tablas existen.

---

## Phase 3: User Story 1 - Ver cómo va una cuenta de Instagram (Priority: P1) 🎯 MVP

**Goal**: la pestaña Resumen con los datos de Meta, la copia cuando Meta falla y los avisos de la
clave.

**Independent Test**: el recorrido 2 y 3 de [quickstart.md](quickstart.md), con el lector falso, y
con el real solo si el dueño lo permite.

### Backend

- [X] T007 [US1] **El puerto y el falso** (research R2). **Hecho el 10/10**:
  - **Las excepciones** son una sola clase sellada, `FalloMeta`, con `SinClave`, `ClaveInvalida` y
    `NoDisponible` dentro. Cada una tiene su `codigo()`, el de la API: `SIN_CLAVE`, `CLAVE_INVALIDA` y
    `META_NO_DISPONIBLE`.
  - **Los tipos** son records dentro de `LectorInstagram`.
  - **El falso** usa el `Clock` del proyecto: un periodo que terminó hace más de una hora es el
    «anterior» y da un 15 % menos, para que se vea la variación.
  - **Pruebas**: 7 en `LectorInstagramFalsoTest`, y siguen en verde `EstructuraModulithTest` y el
    arranque de la aplicación.

  Lo que pedía la tarea:
  - **El puerto**: `J/redes/aplicacion/LectorInstagram.java`, con `cuentas()`, `estadoClave()`,
    `perfil(ig)`, `totales(ig, desde, hasta)`, `alcancePorFormato(ig, desde, hasta)`,
    `serieAlcance(ig, desde, hasta)`, `crecimientoSeguidores(ig, desde, hasta)`,
    `publicaciones(ig)` y `conversaciones(paginaId, desde)`. Sus tipos son records con los campos de
    [data-model.md](data-model.md); los valores numéricos son `Long` o `Double` nulos.
  - **Las excepciones**: `ClaveMetaInvalida`, `SinClaveMeta` y `MetaNoDisponible`, con un mensaje
    sin la clave.
  - **El falso**: `J/redes/infraestructura/LectorInstagramFalso.java`, con dos cuentas ficticias:
    - `@cuenta.prueba.uno`, con 2 360 seguidores, crecimiento y 12 publicaciones con reels;
    - `@cuenta.prueba.dos`, con 74 seguidores y sin crecimiento.

    Tiene un interruptor para pruebas (`simular(Fallo)`) con cinco modos: `NINGUNO`, `CLAVE_INVALIDA`,
    `CLAVE_TEMPORAL`, `META_CAIDA` y `SIN_DM`.
  - **La elección**: `J/redes/infraestructura/RedesConfig.java` elige la implementación por
    `renaser.redes.modo` (`fake` por defecto), como `AgenteConfig`.
  - **Pruebas**: `T/redes/LectorInstagramFalsoTest.java`.
- [X] T008 [US1] **`J/redes/infraestructura/LectorInstagramMeta.java`**. **Hecho el 10/10**:
  - **`LectorInstagramMetaTest`, 11 pruebas** con una Graph API simulada y una clave inventada:
    - las cuentas, con la clave en la cabecera y no en la URL;
    - los totales con nulos;
    - el reintento por límite de uso y el que sigue limitado;
    - el 190 y el caso sin clave, que no llama a Meta;
    - **SC-002**: ni la excepción ni la salida capturada contienen la clave, ni con un error de Meta ni
      con uno de red;
    - el estado de la clave (válida, temporal o inválida);
    - las publicaciones (reel con segundos; carrusel sin estadísticas, con los me gusta del objeto);
    - las conversaciones con la clave de la página, parando en la primera antigua y, si fallan, con el
      motivo sin la clave;
    - el crecimiento.
  - **`RedesConfigTest`, 3 pruebas**: el falso por defecto, `meta` sin clave arranca, y el registro no
    muestra la clave.
  - **La única llamada con la clave en la URL** es `debug_token`, porque Meta lo exige; está anotada
    en research R2.
  - **Corrección del 10/10, con la clave real en local**: Meta a veces corta la conexión («Connection
    reset») al pedir `/media`, y el resumen entero caía con un 502. Ahora un corte de red se reintenta
    dos veces, como un límite de uso; un tiempo agotado no se reintenta, para no alargar la espera de
    las bandejas grandes. Hay una prueba más (12). Las tres cuentas reales cargan en 4–12 s sin caché.
  - **Lo que se corrigió por el camino**: las llaves de `fields` se codifican construyendo la URL
    antes de codificarla.

  Traduce `TAB/server/meta.mjs` e
  `instagram.mjs`, con las mismas métricas, campos y límites:
  - **Cliente**: `RestClient` con conexión y lectura según `RedesProperties`, y la base
    `https://graph.facebook.com/{graphVersion}`.
  - **La clave va en `Authorization: Bearer`**, nunca en la URL. La de la página para las
    conversaciones se pide a Meta y solo vive en memoria.
  - **Reintentos**: con los códigos 4, 17, 32 y 613, dos reintentos tras 2 s y 4 s. La espera se
    puede cambiar en las pruebas.
  - **Errores**:
    - 190 lanza `ClaveMetaInvalida`;
    - sin clave, `SinClaveMeta`;
    - lo demás, `MetaNoDisponible` con `error.message` pasado por `borrar(...)`, que quita las dos
      claves;
    - en los registros solo va la clase y el mensaje limpio.
  - **Lo que traduce de `instagram.mjs`**:
    - las publicaciones, hasta 25 y con 5 a la vez como máximo, con hilos virtuales y un semáforo;
    - las conversaciones, hasta 40 páginas de 10;
    - el crecimiento, que es nulo si Meta no lo da.
  - **Pruebas**: `T/redes/LectorInstagramMetaTest.java` con `MockRestServiceServer` y
    `OutputCaptureExtension`:
    - cada traducción;
    - que la cabecera lleva la clave y la URL no;
    - los reintentos, el 190 y la clave vacía;
    - **SC-002**: un error de Meta que contiene la clave no la deja en la excepción ni en la salida
      capturada.
- [X] T009 [US1] **Hecho el 10/10**:
  - **Los nombres**: el servicio es `ResumenesDeCuenta` y lo que devuelve es el record `ResumenCuenta`,
    para que no se llamen igual.
  - **Lecturas a la vez**: las ocho van en hilos virtuales, como el `Promise.all` del tablero.
  - **Validación**: el `igId` tiene que ser numérico y el periodo, de 7, 14 o 30 días; si no, 400.
  - **Pruebas**: 9 en `ResumenesDeCuentaTest`: los tres periodos, la cuenta completa, menos de 100
    seguidores sin ceros inventados, la bandeja de mensajes sin respuesta, el periodo anterior que
    falla, 404 y 400, y Meta caída o con la clave inválida.

  **Pedido original**: `J/redes/aplicacion/ResumenCuenta.java` arma `ResumenCuenta` (`buildDashboard`
  de `instagram.mjs:125-161`):
  - **Periodos**: el periodo y el anterior se calculan con el `Clock` del proyecto.
  - **La cuenta** tiene que estar entre las de `cuentas()`; si no, lanza `RecursoNoEncontradoException`.
  - **El periodo anterior** puede fallar: entonces es null, sin romper el resumen.
  - **Las conversaciones** pueden no estar disponibles, con su motivo.
  - **Ningún nulo pasa a cero.**
  - **Pruebas**: `T/redes/aplicacion/ResumenCuentaTest.java` con el falso, con los periodos de 7, 14
    y 30 días, menos de 100 seguidores, `SIN_DM` y el periodo anterior que falla.
- [X] T010 [US1] **Hecho el 10/10**: 8 pruebas en `CacheRedesTest`, con un reloj que solo avanza
  cuando la prueba lo pide y la tabla en memoria. Cubren:
  - los 10 minutos;
  - una clave por cuenta y periodo, y `actualizar`;
  - la copia con su fecha;
  - la copia marcada cuando Meta falla, con la fecha original y el motivo;
  - sin copia, el fallo sube y no se queda en memoria;
  - una cuenta ajena o un periodo raro no usan la copia;
  - el estado en memoria y sin copia;
  - dos peticiones a la vez hacen una sola pregunta.

  Las cuentas viajan en `CuentasLeidas`, con la misma marca de copia que el resumen.

  **Pedido original**: `J/redes/aplicacion/CacheRedes.java` con la entidad `J/redes/dominio/CopiaRedes.java`
  y su repositorio (research R3):
  - **Caché**: 10 minutos por clave (`cuentas`, `estado` y `resumen:{ig}:{dias}`), con
    `ConcurrentHashMap` y un solo cálculo a la vez por clave. `actualizar` invalida la entrada.
  - **Copia**: cada respuesta buena reescribe `redes_copia` (salvo la del estado). Si Meta falla, se
    devuelve la copia con `copia = true`, `copiaMotivo` y `generadoEn`; sin copia, la excepción sigue.
  - **Pruebas**: `T/redes/aplicacion/CacheRedesTest.java` con un reloj falso: que caduca a los 10
    minutos, `actualizar`, la copia ante cada fallo, el error sin copia y que dos peticiones a la vez
    hacen un solo cálculo.
- [X] T011 [US1] **Hecho el 10/10**:
  - **Pruebas**: 8 en `RedesAdminIT`, que cubren el estado (válida y temporal), las cuentas con la de por
    defecto, la forma del resumen, la cuenta pequeña, los 400 y el 404, la caché con su copia, el 502 y
    el 503 con su código y SC-002. El backend pasa de 792 a **838 pruebas**, todas en verde.
  - **Los datos que faltan no viajan como `null`**: el proyecto tiene
    `default-property-inclusion: non_null`, así que un dato que Meta no dio no aparece en el JSON. La
    consola tiene que tratarlo como opcional (T012).
  - **`CacheRedes.olvidar()`** sirve para que cada prueba de integración empiece sin nada en memoria.
  - **Contrato**: las tres rutas y sus 7 esquemas ya están en `contracts/openapi-crm.yaml`.
  - **Sin `api:gen`**: el cliente generado de `main` está desactualizado (solo tiene 11 operaciones), y
    regenerarlo metía decenas de archivos ajenos. Como la consola usa servicios escritos a mano desde
    la 004, se dejó como estaba.

  **Pedido original**: `J/redes/web/RedesAdminController.java` con
  `@ConditionalOnProperty(renaser.gestion-eventos=true)`. Sus rutas son `GET /api/admin/redes/estado`,
  `GET /api/admin/redes/cuentas` (con `porDefecto`: `cuentaPorDefecto`, si no `renaser.consulting`,
  si no la primera) y `GET /api/admin/redes/cuentas/{igId}/resumen?dias=&actualizar=`.
  - **Validación**: 400 si `igId` no son dígitos o `dias` no es 7, 14 o 30.
  - **Errores**: `J/redes/web/ManejadorRedes.java` (`@RestControllerAdvice(basePackages=…)`)
    devuelve 503 con `codigo` `SIN_CLAVE` o `CLAVE_INVALIDA`, y 502 con `META_NO_DISPONIBLE`, sin la
    clave.
  - **Contrato**: fusionar las tres rutas y sus esquemas en `contracts/openapi-crm.yaml`.
  - **Pruebas**: `T/redes/RedesAdminIT.java` con MockMvc y el falso:
    - cada ruta, el 400 y el 404;
    - la caché y `actualizar`;
    - `copia: true` con `META_CAIDA`;
    - el 503 y el 502 sin copia;
    - que ninguna respuesta contiene `CLAVE-DE-PRUEBA-123`.

### Consola (en paralelo con el backend)

- [X] T012 [P] [US1] **`UI/core/redes/redes-api.ts`** con su spec. **Hecho el 10/10**:
  - **4 pruebas**: el estado y las cuentas, el parámetro `actualizar` solo cuando se pide, el resumen con
    su periodo, y `avisoDeError`.
  - **Campos opcionales (`?`)**: los datos que pueden faltar lo son, porque el backend no envía los
    nulos (T011).
  - **`avisoDeError`** traduce cinco casos: `SIN_CLAVE`, `CLAVE_INVALIDA`, `META_NO_DISPONIBLE` (con el
    detalle de Meta, que ya llega sin la clave), `SIN_CONEXION` y el `detail` del servidor para todo lo
    demás. Va con `HttpClient` y
  `firstValueFrom`, como `UI/core/plantillas/plantillas-api.ts`:
  - `estado()`, `cuentas()` y `resumen(igId, dias, actualizar)`, con sus interfaces del contrato;
  - los errores 502 y 503 se traducen a un aviso con su `codigo`.
- [X] T013 [P] [US1] **`UI/shared/graficos/linea.ts`** con su spec. **Hecho el 10/10**: 5 pruebas, contando las de `escala.ts` (`pasoBonito`, `rejilla` y `diaMes`, compartidas con las columnas). Es la serie diaria de
  `TAB/web/index.html:451-480`:
  - la rejilla con `niceStep`, el área, las marcas de inicio, mitad y fin en `dd/mm`, y el último
    punto destacado;
  - los colores con tokens;
  - `role="img"`, un `aria-label` con el resumen y una tabla `.sr-only` con los datos;
  - «Sin datos en el periodo» si la serie está vacía.
- [X] T014 [P] [US1] **`UI/shared/graficos/donut.ts`** con su spec. **Hecho el 10/10**: 4 pruebas. Una encontró un fallo de verdad: Angular quita el espacio entre etiquetas y el lector de pantalla habría leído «Me gusta700». Es el reparto de
  `TAB/web/index.html:498-508`: el total en el centro, la leyenda con cantidad y porcentaje, «Sin
  interacciones en el periodo», tokens `--tono-*` y la tabla accesible.
- [X] T015 [P] [US1] **`UI/shared/graficos/barras-embudo.ts`** con su spec. **Hecho el 10/10**: 5 pruebas. Es una lista con las cifras en texto y las barras ocultas al lector de pantalla, así que no necesita tabla aparte. Tiene dos modos:
  - **barras horizontales** (`TAB/web/index.html:510-519`);
  - **embudo** (`:482-496`), en escala logarítmica, con «base», «→ %» entre pasos y filas
    «pendiente» rayadas, con la nota de la escala.

  Lleva la tabla accesible.
- [X] T016 [P] [US1] **`UI/shared/graficos/columnas.ts`** con su spec. **Hecho el 10/10**:
  - 4 pruebas;
  - la consola pasa de 614 a 636 pruebas en verde;
  - `ng build` compila, y sus tres avisos de tamaño son de archivos anteriores. Es el tiempo de visualización
  de `TAB/web/index.html:521-536`: hasta 8 columnas, la mejor destacada, la etiqueta de valor y de
  fecha, el enlace a la publicación en cada una, y «No hay reels en las últimas publicaciones».
- [X] T017 [US1] **El encabezado de `UI/features/redes/redes-page.ts`**. **Hecho el 10/10**:
  - **Pruebas**: `redes-page.spec.ts` pasa de 3 a 10 pruebas, y la consola, de 636 a 643, todas en
    verde. `ng build` compila. Cubren:
    - las pestañas;
    - la cuenta por defecto y su línea de periodo;
    - la cuenta y el periodo que se recuerdan;
    - cambiar el periodo y la cuenta;
    - «Actualizar» con `actualizar=true`;
    - el aviso de clave temporal y el de copia guardada;
    - la clave inválida y el 503 como alertas, sin cifras;
    - la foto que no carga, que pasa a iniciales;
    - una respuesta vieja que no pisa a la nueva.
  - **Datos**: el estado de la página son signals; el resumen queda en `resumen()` para la pestaña
    (T018).

  Lo que pedía la tarea:
  - **La cuenta**: un `<select>` con «@usuario · N seg.». Si la guardada ya no está, se abre
    `porDefecto`.
  - **El periodo**: «7 d», «14 d» y «30 d» con `aria-pressed`.
  - **«Actualizar»**, desactivado mientras carga.
  - **La foto** con `referrerpolicy="no-referrer"` y, si falla, `UI/shared/ui/avatar.ts`.
  - **El nombre**, los seguidores, las publicaciones y la línea del periodo («Periodo … – …,
    comparado con los N días anteriores, datos de Meta del …»).
  - **Avisos**: la clave que falta, no es válida o es temporal, con fecha; la copia guardada, con su
    fecha y su motivo; y los errores.
  - **Lo que se recuerda**: la cuenta y el periodo, en `localStorage` con `try/catch`.
  - **Pruebas**: ampliar `redes-page.spec.ts`.
- [X] T018 [US1] **`UI/features/redes/resumen-redes.ts`** con su spec (FR-009 y FR-010). **Hecho el
  10/10**:
  - **Los cálculos** son funciones puras en `resumen-redes-datos.ts`, con las cuentas del tablero.
  - **«Guardados y compartidos»** suma lo que hay, y es «No disponible» solo si faltan los dos.
  - **Pruebas**: 9 de la pestaña, que cubren los diez indicadores en orden, las variaciones relativas y
    en puntos, los seguidores con y sin crecimiento, ningún dato inventado, la serie, el embudo con sus
    pendientes, el aviso de anuncios y los reels en el día de Lima. La consola pasa de 643 a 652, y
    `ng build` compila.

  Lo que pedía la tarea:
  - **Los diez indicadores** con `indicador.ts` (T006), calculados como en
    `TAB/web/index.html:421-438`. La interacción y el CTR van en pp.
  - **La serie** con `linea.ts`: seguidores nuevos o, si no los hay, alcance, con su pico o su total.
  - **El embudo** con `barras-embudo.ts`, con «Agendas» y «Ventas» pendientes.
  - **Las interacciones** con `donut.ts`.
  - **Los formatos** con `barras-embudo.ts`, con el aviso de anuncios de más del 60 % y el alcance
    orgánico.
  - **Los reels** con `columnas.ts`.
  - **Los datos de venta**, como pendientes.
  - **La rejilla** se adapta a 1366 y a 1920.
  - **Pruebas**: cada cálculo con un `ResumenCuenta` de ejemplo, los nulos («—», «n/d» y «No
    disponible») y la cuenta de menos de 100 seguidores.
- [X] T019 [US1] **Revisión visual de la historia 1**. **Hecho el 10/10, con el visto bueno del dueño.**
  - **Cómo se revisó**: contra una base Postgres **temporal**, en el puerto 5436 y en `tmpfs`, porque la
    base de desarrollo tiene las V20–V22 de los flyers, que esta rama no conoce. La de desarrollo no
    tocó la V30.
  - **Dónde**: en tema oscuro y claro, a 1366 × 768.
  - **Lo que se corrigió**:
    - las etiquetas de las tarjetas chocaban con la clase global `.etiqueta`, que las ponía en
      mayúsculas; ahora la clase es `.nombre`;
    - los ejes de la línea y de las columnas medían 9–10 px reales; ahora miden 14 px o más, como
      piden las reglas de 40+;
    - la fecha final de la línea se cortaba; ahora las marcas de los extremos se alinean hacia dentro;
    - «interacciones» salía del centro del donut a 9,5 px; ahora va debajo, en HTML;
    - las tarjetas no llenaban su columna.
  - **Pruebas**: 652 en verde.

  Lo que pedía la tarea:
  - capturas en tema claro y oscuro, a 1366 × 768 y a 1920 × 1080, con el acento cambiado;
  - comparar con el tablero de partida, que debe tener la misma información con el diseño de la
    consola;
  - las capturas van al scratchpad;
  - **el dueño da el visto bueno.**

**Checkpoint**: el Resumen funciona con el falso y está listo para Meta.

---

## Phase 4: User Story 2 - Ver qué publicaciones funcionan (Priority: P1)

**Goal**: la pestaña Contenido.

**Independent Test**: el recorrido 4 de [quickstart.md](quickstart.md).

- [X] T020 [US2] **`UI/features/redes/contenido-redes.ts`** con su spec (FR-011 y FR-015). **Hecho el
  10/10**:
  - **6 pruebas**: el orden por alcance (las que no lo tienen, al final), la marca del periodo, las
    celdas con la fecha de Lima y «—» donde falta un dato, un texto con `<b>` que se ve como texto,
    el enlace en otra pestaña y el caso sin publicaciones.
  - **Comprobado en local con las 25 publicaciones reales de @renaser.consulting.**

  Lo que pedía la tarea:
  - la tabla `.tabla` de `TAB/web/index.html:538-547`, con las publicaciones ordenadas por alcance
    (las que no lo tienen, al final);
  - el formato en `.etiqueta`, la fecha en Lima, las cifras con `miles` o «—», y los segundos
    medios;
  - la marca de «dentro del periodo» con su texto para lectores de pantalla;
  - el enlace en otra pestaña con `rel="noopener"`;
  - el texto siempre como texto, sin `innerHTML`.
  - **Pruebas**: el orden, la marca, los nulos y un texto con `<b>`.
- [ ] T021 [US2] **El flujo e2e `e2e/maestro/10-redes.yaml`**, con el backend `dev` (lector falso):
  - abrir «Redes sociales» desde el menú;
  - ver `@cuenta.prueba.uno` con sus indicadores;
  - cambiar a 7 días y a la otra cuenta (con el aviso de los 100 seguidores);
  - abrir Contenido y ver la primera publicación.

  Se documenta en `e2e/maestro/README.md`.

**Checkpoint**: **primera entrega**. El equipo puede dejar el tablero aparte para el Resumen y el
Contenido.

---

## Phase 5: User Story 3 - Planear las piezas en un pipeline del equipo (Priority: P2)

**Goal**: las ideas en el CRM, compartidas y con auditoría.

**Independent Test**: el recorrido 5 de [quickstart.md](quickstart.md).

- [ ] T022 [US3] **El puerto `J/shared/ports/EstadoDeCampanas.java`**: `Optional<CampanaResumida>
  buscar(UUID campanaId)`, con `CampanaResumida(UUID eventoId, boolean archivada)`.
  - **La implementación**: `J/campanas/aplicacion/EstadoDeCampanasDb.java`, sobre el repositorio de
    campañas.
  - **Prueba**: `T/campanas/EstadoDeCampanasIT.java`.
  - `EstructuraModulithTest` sigue en verde.
- [ ] T023 [US3] **Las ideas** (research R4):
  - **La entidad**: `J/redes/dominio/IdeaContenido.java`, sobre `EntidadBase` y con UUIDv7, y su
    repositorio.
  - **El servicio**: `J/redes/aplicacion/IdeasContenido.java`, con cinco operaciones:
    - `crear`: idempotente por `idPeticion`. Si se repite, devuelve la misma con `nueva = false`;
    - `editar`: gana el último cambio, y una idea quitada da 409;
    - `cambiarEtapa`: si es la misma etapa, no hace nada; una idea quitada da 409;
    - `quitar`: idempotente;
    - `listar(eventoId, desde, hasta)`: sin las quitadas.
  - **Validación**:
    - el título se recorta y va de 1 a 200 caracteres;
    - el guion tiene como máximo 4000;
    - formato, objetivo y etapa, de sus listas;
    - si llega `campanaId`, se comprueba con `EstadoDeCampanas`: si no existe, 422; si `eventoId` no
      es el suyo, 422; y si falta `eventoId`, se rellena.
  - **Auditoría**: `IDEA_CREADA` (con `clave = idPeticion`), `IDEA_EDITADA` (los campos cambiados),
    `IDEA_ETAPA` («X → Y») e `IDEA_QUITADA`, nuevas en `J/shared/audit/Acciones.java`, con el actor
    del cuerpo o «consola».
  - **Prueba**: `T/redes/IdeasContenidoServicioIT.java`.
- [ ] T024 [US3] **Las rutas de las ideas** en `RedesAdminController.java`: `GET /ideas`, `POST /ideas`
  (201, o 200 si se repite), `PUT /ideas/{id}`, `PUT /ideas/{id}/etapa` y `POST /ideas/{id}/quitar`
  (204).
  - **Contrato**: fusionarlas en `contracts/openapi-crm.yaml`.
  - **Pruebas**: `T/redes/IdeasContenidoIT.java` con MockMvc:
    - cada ruta, y el 201 y el 200 al repetir;
    - el 404, el 409 y los 422;
    - el filtro por evento y por fechas;
    - las cuatro filas de auditoría;
    - que una idea quitada no se lista.
- [ ] T025 [US3] **Las ideas en `UI/core/redes/redes-api.ts`**: `ideas(filtro)`, `crearIdea(…,
  idPeticion)`, `editarIdea`, `cambiarEtapa` y `quitarIdea`, con el actor de
  `SettingsStore.staffUsuario`. Al reintentar se repite el `idPeticion`. Se amplía su spec.
- [ ] T026 [US3] **`UI/features/redes/pipeline-redes.ts`** con su spec (FR-016 a FR-021):
  - **Las columnas**: Idea, Guion, Grabado y Programado, como `UI/features/oportunidades/oportunidades-page.ts`,
    con `role="list"` y `.pildora[data-etapa]` con su contador.
  - **Crear**: un formulario arriba con el título, el formato y el objetivo.
  - **Cada tarjeta** lleva el formato, el objetivo, la fecha si la tiene y el evento o la campaña
    (con «archivada» si lo está), y estos botones: «Avanzar a …», «Volver a …», «Editar» y «Quitar»,
    este con confirmación.
  - **Editar** abre un diálogo con todos los campos: el guion, la fecha y hora en Lima, y el evento
    y la campaña, elegidos con las API de eventos y de campañas que la consola ya tiene.
  - **El filtro por evento.**
  - **Para que se vea lo de otros (SC-005)**, la lista se vuelve a pedir al volver a la pestaña, cada
    60 s mientras está visible y después de cada cambio.
  - **Pruebas**: crear, repetir el `idPeticion`, avanzar y volver con el teclado, editar con campaña,
    quitar con confirmación, filtrar y volver a pedir la lista.
- [ ] T027 [US3] **Ampliar `e2e/maestro/10-redes.yaml`**: crear una idea, avanzarla a Guion, editarla
  con una fecha y quitarla.

**Checkpoint**: el pipeline es del equipo.

---

## Phase 6: User Story 4 - Ver las piezas en el calendario (Priority: P2)

**Goal**: el calendario con fechas reales.

**Independent Test**: el recorrido 6 de [quickstart.md](quickstart.md).

- [ ] T028 [US4] **`UI/features/redes/calendario-redes.ts`** con su spec (FR-022):
  - **Las vistas**:
    - semana, con 7 columnas de lunes a domingo;
    - mes, con una rejilla de 6 × 7 y los días de otros meses atenuados.
  - **Cada pieza** va en su día de Lima (`diaLima`), con su hora y el color de su formato
    (`--tono-1..4`).
  - **«Sin fecha»** lista las de Programado sin `publicarEn`, con «Poner fecha», que abre el diálogo
    de T026.
  - **La navegación**: anterior, siguiente y «Hoy», con `hoyEnLima` y `restarDias`.
  - **Pide** `ideas({desde, hasta})` con el rango visible.
  - **Pruebas**: una pieza a las 23:30 de Lima cae en su día y no en el siguiente de UTC; la semana y
    el mes; «Sin fecha»; la navegación; y una pieza sin fecha nunca sale en un día.

**Checkpoint**: el calendario muestra solo días elegidos por una persona.

---

## Phase 7: User Story 5 - Armar un guion a partir de lo que funcionó (Priority: P3)

**Goal**: el generador con plantillas, y guardar el guion como idea.

**Independent Test**: el recorrido 7 de [quickstart.md](quickstart.md).

- [ ] T029 [P] [US5] **`UI/core/redes/generador.ts`** con su spec: la función pura
  `generarGuion({tema, formato, objetivo, tono})`. Tiene las plantillas de `TAB/web/index.html:586-618`
  **copiadas tal cual**: los ganchos por tono (Suave, Directo y Polémico), las partes del reel, el
  carrusel y la historia, las llamadas a la acción por objetivo y el tema por defecto. Las pruebas
  comparan cada combinación con el texto del tablero.
- [ ] T030 [US5] **`UI/features/redes/generador-redes.ts`** con su spec (FR-024 a FR-026):
  - **«Basado en»**: «Tema libre» y las 5 publicaciones con más alcance; la primera se elige y
    rellena el tema. Sin datos de Meta, solo el tema libre.
  - **Los campos**: el formato, el objetivo, el tema y el tono (un deslizador de 1 a 3 con su
    nombre).
  - **El guion** se muestra por partes, con «Borrador hecho con plantillas, para revisar».
  - **«Guardar como idea»** crea la idea en Guion con el título del tema, el formato, el objetivo
    (traducido a la lista de ideas) y el guion.
  - **Pruebas**: la propuesta inicial, generar, sin Meta y guardar.
- [ ] T031 [US5] **Revisión visual del pipeline, el calendario y el generador**, en tema claro y oscuro,
  a 1366 × 768 y a 1920 × 1080. **El dueño da el visto bueno.**

**Checkpoint**: las cinco pestañas funcionan.

---

## Phase 8: Polish & Cross-Cutting Concerns

- [ ] T032 **Accesibilidad para 40+ y teclado en toda la sección**:
  - la letra base de 16 px y la mínima de 14;
  - los controles de 44 y 40 px;
  - el contraste de 7:1 del texto secundario;
  - el foco visible;
  - las pestañas, el pipeline, el calendario y el generador, solo con el teclado;
  - si se añadió un par de tokens, registrarlo en `UI/shared/ui/contraste.spec.ts`.

  Se anota lo que se corrigió.
- [ ] T033 [P] **Documentación**:
  - `J/redes/README.md`: qué lee, la caché, la copia, la configuración `RENASER_REDES_*` sin valores,
    y cómo probar con el falso;
  - `deploy/README` o el documento de despliegue que corresponda: dónde poner la clave;
  - `e2e/maestro/README.md`, con el flujo 10.
- [ ] T034 **Todas las pruebas en verde**: `./mvnw verify`, `ng test` y los e2e 00 a 04 y 10. El 05
  ya fallaba. Se cuentan solo los informes de esta ejecución y se comparan con T001.
- [ ] T035 **Recorrer [quickstart.md](quickstart.md)** con el falso, en los dos temas. Con Meta real
  solo si el dueño lo permite, con la clave en el entorno de la terminal y nunca en un archivo. Se
  anota lo comprobado.

---

## Phase 9: Despliegue

- [X] T036 **Fijar el número de la migración**, justo antes del PR. **Hecho el 10/10**:
  - **El dueño decidió que la 006 entra en `main` antes que la 003.** La migración pasa de V30 a
    **`V20__redes_sociales.sql`**, el primer número libre después de V19.
  - **Lo que queda pendiente**: la 003 tiene que renumerar sus V20–V22 a V21–V23 antes de su PR, y la
    rama `new-chatbot` de Ricardo tiene que coordinar las suyas.
  - **Pruebas**: el backend pasa 839, todas en verde.
  - **La base de desarrollo no se tocó**: la V30 solo llegó a aplicarse en la base temporal de las
    revisiones.

  Lo que pedía la tarea:
  1. ver la V más alta de `main` en ese momento y de las ramas que entren antes (la 003 y
     `new-chatbot`);
  2. renombrar `V30__redes_sociales.sql` al primer número libre;
  3. correr de nuevo `MigracionRedesIT`.

  En la base local, si ya se aplicó como V30, se borra su fila de `flyway_schema_history` y sus dos
  tablas **solo con la palabra del dueño** y tras un respaldo.
- [ ] T037 **Respaldo de la base de producción antes de la migración. Solo lo hace el dueño, y solo con
  su palabra.** Es el procedimiento de T051 de la 003, por SSM, con `pg_dump` a `respaldos/` y
  comprobando que el archivo no está vacío. **Sin este respaldo no se fusiona.**
- [ ] T038 **La clave en producción. La pone el dueño.**
  - Hay que añadir `RENASER_REDES_MODO=meta` y `RENASER_REDES_META_TOKEN` al entorno de la instancia,
    donde estén hoy las demás variables.
  - Si hiciera falta crear algo en AWS (SSM u otro), se explica antes qué se crea y se espera su sí.
  - No se cambian `TICKET_*`, `DOMINIO`, `PANEL_HASH` ni las `META_*` de WhatsApp.
- [ ] T039 **El PR de `006-redes-sociales`**, con `main` traído a la rama y T034 corrido de nuevo.
  No toca `agent-service/` ni `whatsapp/`. No se fusiona el día de un evento.
- [ ] T040 **Tras el despliegue**:
  - la migración aplicada es la de T036;
  - `GET /api/admin/redes/estado` da `meta` y `VALIDA`, y sin la clave del panel da 401;
  - las tres cuentas cargan;
  - `docker compose logs app | grep -c` con los primeros caracteres de la clave da 0, sin mostrarla.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (1)**: sin dependencias.
- **Foundational (2)**: T002 y T003, uno detrás de otro (la migración necesita el módulo). T004, T005
  y T006 a la vez desde el principio.
- **US1 (3)**: depende de la fase 2.
- **US2 (4)**: depende de T012 y T017 de la US1.
- **US3 (5)**: depende de la fase 2. Puede ir en paralelo con la US1.
- **US4 (6)**: depende de T024 a T026.
- **US5 (7)**: T029 no depende de nada. T030 depende de T017 (los datos) y de T025 (guardar).
- **Polish (8)** y **Despliegue (9)**: al final. T036 y T037 van antes de fusionar.

### Dentro de cada fase

```text
Fase 3:  T007 ──► T008 ──┐
         T007 ──► T009 ──┴─► T010 ──► T011
         T012, T013, T014, T015, T016 (a la vez) ──► T017 ──► T018 ──► T019
Fase 5:  T022 ──► T023 ──► T024 ──► T025 ──► T026 ──► T027
```

### Parallel Opportunities

- **Fase 2**: T004, T005 y T006 a la vez, y con T002.
- **Fase 3**: el backend (T007 → T011) y los gráficos de la consola (T012 → T016) a la vez.
- **Entre historias**: el backend de la US3 (T022 → T024) puede ir en paralelo con la consola de la
  US1.
- **T029**, en cualquier momento.

---

## Parallel Example: fase 3

```bash
Task: "T008 LectorInstagramMeta con MockRestServiceServer"
Task: "T013 shared/graficos/linea.ts con su spec"
Task: "T014 shared/graficos/donut.ts con su spec"
Task: "T015 shared/graficos/barras-embudo.ts con su spec"
Task: "T016 shared/graficos/columnas.ts con su spec"
```

---

## Implementation Strategy

### MVP: historias 1 y 2

1. T001 y la fase 2: el menú con la sección vacía y las tablas.
2. La US1, con el falso en `dev`.
3. La US2.
4. **Parar y validar** con el recorrido 1 a 4 de [quickstart.md](quickstart.md) y T019.

### Entregas siguientes

1. La US3, el pipeline.
2. La US4, el calendario.
3. La US5, el generador.
4. Polish y despliegue, con T036 (el número), T037 (el respaldo) y T038 (la clave) antes de fusionar.

### Una tarea a la vez

Para cada tarea: entrevista con el dueño solo si hay una decisión suya, después implementar,
verificar, marcar la tarea con «**Hecho el dd/mm**» y darle los comandos de commit. **El commit y el
push los hace el dueño.**

---

## Notes

- Una tarea marcada [P] toca otro archivo y no depende de nada pendiente.
- Commits en Conventional Commits y **sin líneas de atribución**.
- La migración no se edita después de aplicarla en la base local.
- Nada de esto se despliega el día de un evento.
