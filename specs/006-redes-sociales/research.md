# Research: Redes sociales en el CRM

**Fase 0 de** [plan.md](plan.md) · **Fecha**: 2026-10-10

Cada decisión sale de leer dos cosas:

- **El CRM**: la rama `006-redes-sociales`, que es `main` en `a659f32` más la spec.
- **El tablero de partida**: `renaser-command-center`, con `server/meta.mjs`, `server/instagram.mjs`,
  `server/server.mjs` y `web/index.html`.

No queda ningún «NEEDS CLARIFICATION» abierto.

Lo que el código de hoy obliga a tener en cuenta:

- **El tablero** es un servidor Node sin dependencias. Hace unas 30 llamadas de lectura a la Graph API
  de Meta por cuenta y periodo, cachea 10 minutos en memoria y guarda la última respuesta buena en
  `data/`. **Pone la clave en la URL** (`access_token=`), pero la borra de los mensajes de error.
- **Pipeline, calendario y generador** viven solo en el navegador (`localStorage`). El calendario
  reparte las piezas «Programado» por `índice % 7`, así que el día lo pone el índice y no una
  persona.
- **WhatsApp ya usa Meta**: `renaser.meta.*` y las variables `META_APP_ID`, `META_GRAPH_VERSION`,
  etc. en `application.yaml:149-165` y `deploy/compose.yaml:100-108`. Su cliente
  (`whatsapp/config/CanalConfig.java`) es de Edson y está en un subpaquete interno: **no se toca ni
  se reutiliza**.
- **En `main` no hay** caché, ni copia guardada, ni idempotencia por `idPeticion` (la trae la 003, que
  todavía no está fusionada), ni componentes de gráficos. Los de la 004 (T023–T025) quedaron sin
  hacer.
- **Las migraciones están en conflicto entre ramas**:

  | Rama | Migraciones |
  |---|---|
  | `main` | Llega a V19 |
  | La 003 (PR #1) | Trae V20–V22 |
  | La 005 | Planea V23 |
  | `new-chatbot`, de Ricardo | Tiene sus propias V20–V25, y la V20 de la 003 copiada como V26 |

---

## R1. Un módulo nuevo, `redes`

**Decision**: un paquete de primer nivel, `com.renaser.crm.renaser_crm.redes`, con su `package-info.java` y
`@ApplicationModule(displayName = "Redes sociales")`, como `campanas`. Por dentro se organiza en
`dominio/`, `aplicacion/`, `infraestructura/` y `web/`.

- **Sus tablas**: `redes_copia` e `idea_contenido` (R3 y R4). No escribe fuera de ellas.
- **Eventos y campañas**: los referencia solo por id. Para comprobar que una campaña existe, saber
  su evento y si está archivada, usa un puerto nuevo en `shared/ports`,
  `EstadoDeCampanas`, implementado dentro de `campanas`. Así no importa `campanas.dominio`, que es
  interno.
- **Auditoría**: por `shared.audit`, que es interfaz con nombre.
- **Verificación**: `EstructuraModulithTest` (`ApplicationModules.verify()`) lo comprueba solo.

**Rationale**: no tiene nada en común con las campañas salvo el id. Un módulo propio deja claro qué
lee y qué escribe, y es lo que pide el `package-info` de `campanas`: «no escribe nada fuera de sus
tablas».

**Alternatives considered**:
- **Un subpaquete de `campanas`.** Se descarta: mezcla métricas de Instagram con la lógica de las
  campañas, y el módulo ya es grande.
- **Leer la tabla `campana` con SQL directo.** Se descarta: rompe la frontera del módulo.

## R2. El puerto `LectorInstagram`: el real con Meta y el falso en `dev`

**Decision**: un puerto en `redes/aplicacion/LectorInstagram.java` con estas operaciones: `cuentas()`,
`estadoClave()`, `totales(ig, desde, hasta)`, `alcancePorFormato`, `serieAlcance`,
`crecimientoSeguidores`, `publicaciones(ig)`, `conversaciones(pagina, desde)` y `perfil(ig)`. Cada una
es la traducción directa de una función de `instagram.mjs`. Tiene dos implementaciones.

**`LectorInstagramMeta`** (infraestructura):
- **Cliente**: `RestClient` con conexión de 3 s y lectura de 10 s, y la base
  `https://graph.facebook.com/{version}`.
- **La clave va en la cabecera `Authorization: Bearer`, no en la URL.** Así nunca aparece en registros
  de acceso ni en mensajes de error con la URL, lo que mejora `meta.mjs`. La clave de la página, que
  hace falta para contar las conversaciones, se pide a Meta en cada consulta y solo vive en memoria.

  **Una sola excepción** (hallada en T008): `debug_token`, que dice si la clave es temporal y cuándo
  vence (FR-014). Meta exige la clave a inspeccionar en el parámetro `input_token` de la URL. Viaja
  cifrada por HTTPS, el lector nunca registra una URL, y `borrar` la quita de cualquier error de red
  que la repita.
- **Reintentos**: con los códigos de límite de uso de Meta (4, 17, 32 y 613), dos reintentos con
  2 s y 4 s de espera, como `meta.mjs`.
- **Errores**:
  - el código 190 lanza `ClaveMetaInvalida`;
  - los demás, `MetaNoDisponible`, con el mensaje de Meta (`error.message`) **pasado por un
    `borrar(clave)` que quita la clave y la de la página**, como `scrub` de `meta.mjs`;
  - en los registros va solo la clase de la excepción y ese mensaje limpio, nunca el cuerpo, como
    `HttpAgentClient`.
- **Llamadas a la vez**: las 25 publicaciones se piden con un máximo de 5 a la vez (`pool` de
  `meta.mjs`), sobre hilos virtuales, con un semáforo.
- **El resumen**, que es la función `buildDashboard`, lo arma un servicio de aplicación,
  `ResumenCuenta`, y no el adaptador, para que se pruebe con el falso.

**`LectorInstagramFalso`** (infraestructura) se usa en `dev` y en `test`:
- **Datos fijos** de dos cuentas de prueba, `@cuenta.prueba.uno` y `@cuenta.prueba.dos`, marcadas
  como ficticias, sin nada real.
- Permite **simular** una clave inválida, una temporal, una bandeja de mensajes caída y una cuenta de
  menos de 100 seguidores.

**Configuración**: `RedesProperties` (`@ConfigurationProperties("renaser.redes")`), con un
constructor compacto que pone los valores por defecto, como `CampanasProperties`:

| Propiedad | Variable | Por defecto |
|---|---|---|
| `modo` | `RENASER_REDES_MODO` | `fake`. En `meta`, habla con Meta |
| `meta.token` | `RENASER_REDES_META_TOKEN` | Vacío |
| `meta.graph-version` | `RENASER_REDES_META_GRAPH_VERSION` | `v26.0`, la del tablero |
| `meta.cuenta-por-defecto` | `RENASER_REDES_IG_POR_DEFECTO` | Vacío: la de `renaser.consulting`, o la primera |
| `meta.connect-timeout-ms` y `meta.read-timeout-ms` | — | 3000 y 10000 |

- **El prefijo `RENASER_REDES_`** evita el choque con las `META_*` de WhatsApp: son otra app de Meta
  y otra clave.
- **Despliegue**: `deploy/compose.yaml` y `deploy/env.ejemplo` ganan esas líneas.
- **Elección de la implementación**: `@ConditionalOnProperty(renaser.redes.modo)`, como
  `AgenteConfig`. `application-dev.yaml` fija `fake`.
- **A diferencia de WhatsApp, sin clave no se para el arranque**: en modo `meta` con la clave vacía,
  `estadoClave()` devuelve `FALTA` y la sección lo dice (caso borde de la spec).

**Rationale**: es el patrón del proyecto para cada puerto externo, con un real y un falso por
configuración, y la constitución VI lo exige en `dev`. Con la clave en la cabecera, la regla de
FR-005 se cumple por construcción, y además se prueba (SC-002).

**Alternatives considered**:
- **Reutilizar el cliente de Meta de WhatsApp.** Se descarta: es de otro dueño, es interno, y lleva
  otra clave y otros permisos.
- **Mantener el Node aparte.** El dueño lo descartó.

## R3. Caché de 10 minutos y la copia guardada

**Decision**:
- **Caché en memoria**: un `ConcurrentHashMap<clave, (instante, valor)>` en `CacheRedes`, con la
  clave `cuentas`, `estado` o `resumen:{ig}:{dias}` y 10 minutos de vida.
  - **Un cálculo por clave**: si dos peticiones piden lo mismo a la vez, la segunda espera el
    resultado de la primera (`computeIfAbsent` de un `CompletableFuture`). Así no se dispara Meta
    dos veces.
  - **«Actualizar»** (`actualizar=true`) quita la entrada antes de pedir.
- **Copia guardada**: la tabla `redes_copia`, una fila por clave (`cuentas` o `resumen:{ig}:{dias}`),
  con el JSON en `text` y `generado_en`. Se escribe (o se reescribe) con cada respuesta buena. Si
  Meta falla, el servicio devuelve la copia con `copia: true`, `copiaMotivo` (el mensaje limpio de
  R2) y su fecha. Si no hay copia, propaga el error (FR-013 y SC-004).
- **El estado de la clave**: `debug_token` de Meta, con la misma clave como `input_token`, como hace
  `meta.mjs`. Se cachea 10 minutos. Devuelve `FALTA`, `VALIDA`, `TEMPORAL` (con `venceEn`) o
  `INVALIDA`.

**Rationale**:
- La aplicación corre en una sola instancia (EC2 con Compose), así que un mapa en memoria basta y no
  añade dependencias.
- Postgres es donde el CRM guarda todo, y una columna `text` sigue la costumbre de la casa (JSON en
  `text` por H2).

**Alternatives considered**:
- **Spring Cache con Caffeine.** Se descarta: es una dependencia nueva para un solo mapa.
- **Guardar la copia en `AlmacenLandings`.** Se descarta: es interno de `campanas`, guarda solo HTML
  y no sabe cuál es la última copia.
- **Archivos en disco, como `data/` del tablero.** Se descarta: el contenedor no conserva su disco
  entre despliegues.

## R4. Las ideas del pipeline: `idea_contenido`

**Decision**: una tabla nueva, `idea_contenido` ([data-model.md](data-model.md)).

- **Identidad**: id UUIDv7 (`Uuid7`), sobre `EntidadBase`.
- **Listas cerradas** con CHECK: `formato`, `objetivo` y `etapa`.
- **Campos opcionales**: `guion`, `publicar_en` (un instante), y `evento_id` y `campana_id`, con FK
  a `evento` y a `campana`.
- **Quitar no borra**: rellena `quitada_en` y `quitada_por`.
- **Idempotencia** al crear: `id_peticion` es único. Si llega otra vez, devuelve la misma idea con
  200, como `/versiones/manual` de la 003.
  - Editar, cambiar de etapa y quitar son idempotentes por naturaleza, porque fijan un estado.
  - Si dos personas cambian lo mismo, gana el último cambio (caso borde de la spec).
- **Coherencia**: si llega `campanaId`, el servicio lo comprueba con `EstadoDeCampanas` (R1).
  - Si no existe, 422.
  - Si llega `eventoId` y no coincide con el de la campaña, 422.
  - Si solo llega la campaña, el servicio rellena `eventoId` con el suyo.
- **Auditoría**: cuatro acciones nuevas en `Acciones`, todas con la entidad `IDEA_CONTENIDO`:

  | Acción | Cuándo |
  |---|---|
  | `IDEA_CREADA` | Al crear una idea |
  | `IDEA_EDITADA` | Al editarla. El detalle dice qué campos cambiaron, también la asociación |
  | `IDEA_ETAPA` | Al cambiar de etapa: «GUION → GRABADO» |
  | `IDEA_QUITADA` | Al quitarla |

  - El actor sale del cuerpo (el nombre de Ajustes), o «consola» si viene vacío, como
    `GestionPlantillas.actorDe`.
  - La creación guarda el `idPeticion` en `clave`.
- **Número de la migración**: **no se fija hasta la fusión**. En la rama se llama
  `V30__redes_sociales.sql`, alto a propósito, para no chocar con las V20–V22 de la 003 que ya están
  aplicadas en la base local de desarrollo. Antes del PR se renombra al primer número libre en
  `main` en ese momento (tarea explícita). Hay que coordinarlo con Ricardo por `new-chatbot`.

**Rationale**:
- Quitar sin borrar respeta FR-019 y la auditoría de solo inserción.
- La FK a `campana` ya tiene precedente (`bot_respuesta.campana_id`, V17).

**Alternatives considered**:
- **Borrar de verdad.** Se descarta por FR-019.
- **Una tabla de etapas configurable.** Se descarta: las cuatro etapas son las del tablero, y
  cambiarlas es otra decisión (supuesto de la spec).

## R5. La API: `/api/admin/redes/…`

**Decision**: un `RedesAdminController` con
`@ConditionalOnProperty(renaser.gestion-eventos=true)`, como los demás de la consola, detrás del
`basic_auth` de Caddy en `/api/admin*`. Sus rutas, en [contracts/redes-api.yaml](contracts/redes-api.yaml):

| Ruta | Para qué |
|---|---|
| `GET /api/admin/redes/estado` | Modo y estado de la clave |
| `GET /api/admin/redes/cuentas` | Las cuentas que la clave puede leer |
| `GET /api/admin/redes/cuentas/{igId}/resumen?dias=7\|14\|30&actualizar=` | Lo de `buildDashboard`, con `copia`, `copiaMotivo` y `generadoEn` |
| `GET /api/admin/redes/ideas?eventoId=&desde=&hasta=` | Las ideas sin quitar, filtrables por evento y por fecha de publicación (para el calendario) |
| `POST /api/admin/redes/ideas` | Crear, con `idPeticion`: 201, o 200 si se repite |
| `PUT /api/admin/redes/ideas/{id}` | Editar |
| `PUT /api/admin/redes/ideas/{id}/etapa` | Cambiar de etapa |
| `POST /api/admin/redes/ideas/{id}/quitar` | Quitar, con `actor` |

- **Errores**: `MetaNoDisponible` sin copia da 502, y `ClaveMetaInvalida` sin copia, 503. Los dos van
  como `ProblemDetail` con un `codigo` y sin la clave, en un `ManejadorRedes` con
  `@RestControllerAdvice(basePackages=…)`, como `ManejadorCampanas`.
- **Validación**: `igId` solo dígitos (400) y `dias` solo 7, 14 o 30 (400).
- **Contrato**: se fusiona en `contracts/openapi-crm.yaml` en la misma tarea que crea cada ruta.
- **En la consola**, como el resto desde la 004, va un servicio hecho a mano con `HttpClient` y
  `firstValueFrom` en `core/redes/redes-api.ts`, con sus interfaces y su prueba.

**Rationale**: sigue las convenciones de la consola (`/api/admin`, `ProblemDetail`, servicios hechos a
mano) y no expone nada sin la clave del panel (FR-003).

## R6. Los gráficos: SVG propio en `shared/graficos/`

**Decision**: componentes SVG propios, sin librería, con los nombres que la 004 ya les reservó en sus
T023–T025:

| Componente | Qué dibuja | Dónde se usa en la 006 |
|---|---|---|
| `shared/graficos/linea.ts` | Serie diaria con área, rejilla «bonita» (`niceStep` del tablero), marcas de inicio, mitad y fin, y el último punto destacado | La serie diaria |
| `shared/graficos/donut.ts` | Partes con total al centro y leyenda con cantidad y porcentaje | El reparto de interacciones |
| `shared/graficos/barras-embudo.ts` | Barras horizontales, y un modo «embudo» en escala logarítmica, con paso en porcentaje y filas «pendiente» | El alcance por formato y el embudo |
| `shared/graficos/columnas.ts` | Columnas | El tiempo de visualización de los reels |
| `shared/ui/indicador.ts` | Tarjeta de indicador con la variación (`describirVariacion`), sacada del patrón de `inicio-page.ts:83-113` | Los diez indicadores |

- **Colores**: los tokens `--tono-1..6-fondo/texto`, `--acento` y `--borde`, nunca hex. Así funcionan
  el tema oscuro y el acento de Ajustes.
- **Accesibilidad**: `role="img"` y un `aria-label` con el resumen. Debajo, una tabla con los mismos
  datos, visible para los lectores de pantalla (`.sr-only` local, porque no es global).
- **Pruebas**: cada gráfico tiene su `.spec.ts` (geometría y accesibilidad).
- **Inicio no se toca en esta spec.** Puede adoptarlos después (T028 de la 004).

**Rationale**:
- El tablero ya los dibuja en SVG a mano, y la consola también (`kpis-page.ts:212-232`).
- Una librería de gráficos sería una dependencia nueva para cinco formas simples.
- Hacerlos con los nombres de la 004 adelanta su trabajo en vez de duplicarlo.

**Alternatives considered**: **Chart.js o ECharts.** Se descarta: son dependencias pesadas y no
siguen los tokens.

## R7. La foto de perfil

**Decision**: se muestra con `<img [src]="foto" referrerpolicy="no-referrer">`, como
`vista-previa.ts:73`. Si no carga (`(error)`), se cambia por `shared/ui/avatar.ts`, con las
iniciales.

**Rationale**:
- No hay CSP ni en `index.html`, ni en Caddy, ni en Spring, así que el CDN de Meta no se bloquea.
- Las URL de Meta van firmadas y caducan, así que la alternativa con iniciales hace falta.

**Alternatives considered**: **Pasar la imagen por el servidor del CRM.** Se descarta en esta spec:
añade una ruta y descargas por cada carga, y no lo pide ningún requisito.

## R8. Fechas, números y zona horaria

**Decision**:
- **El servidor** devuelve instantes ISO-8601 en UTC. Los periodos de Meta son móviles, como en
  `instagram.mjs`: ahora menos 7, 14 o 30 días, comparados con el tramo anterior igual.
- **La consola**:
  - formatea los números con `shared/numeros.ts` (`miles`, `porcentaje`, `variacion` y
    `describirVariacion`) y «—» si falta un dato;
  - formatea las fechas con `Intl.DateTimeFormat('es-PE', { timeZone: 'America/Lima' })`, en
    `core/redes/formato.ts`, porque `shared/fechas.ts` usa la zona del navegador;
  - calcula los días del calendario con `hoyEnLima` y `restarDias` (`core/kpis/kpis.ts:86-99`).
- **`publicar_en`** se guarda como instante. La consola lo pide y lo pinta en la hora de Lima.
- **La variación en puntos (pp)** de la interacción y del CTR es un caso que `describirVariacion` no
  cubre. Se añade en `core/redes/formato.ts`, con su prueba.

**Rationale**: así se reutiliza lo que hay, y la zona de Lima es explícita donde importa (FR-015).

## R9. La sección en el menú y su ruta

**Decision**:
- **El menú**: en `core/navegacion/navegacion.ts`, se quita `{ etiqueta: 'Redes sociales', icono:
  'redes' }` de `PROXIMAMENTE` y se añade `{ ruta: '/redes', etiqueta: 'Redes sociales', icono:
  'redes' }` al grupo `resultados`, detrás de KPIs y Métricas.
- **La ruta**: `/redes`, en `app.routes.ts`, con `canActivate: [conSesion]` y
  `loadComponent: features/redes/redes-page.ts`.
- **Lo que se recorre solo**: `TODOS`, `itemActivo`, `migasDe` («Resultados › Redes sociales») y el
  menú del móvil («Más»).
- **Pruebas que cambian, en la misma tarea**: `navegacion.spec.ts` (`:19-25` y `:38-44`),
  `app.spec.ts:117-128` y `shared/menu-movil.spec.ts:82-93`.
  - `app.spec.ts:21-24` y `:136-145` no cambian: los canales Facebook, Instagram y TikTok siguen
    «Próximamente» como canales de mensajería.
  - Ningún flujo de Maestro menciona «Redes sociales».
- **Las pestañas**: `shared/ui/pestanas.ts` (`@angular/aria`, ya usada) con Resumen, Contenido,
  Pipeline, Calendario y Generador.
- **Lo que se recuerda en el navegador**: la pestaña, la cuenta y el periodo, en `localStorage` con
  `try/catch`. Son comodidades de cada persona (FR-002 y FR-007).

## R10. El pipeline, el calendario y el generador en la consola

**Decision**:
- **El pipeline**: columnas por etapa como `oportunidades-page.ts` (rejilla con `scroll-snap`,
  `role="list"`, `.pildora[data-etapa]` con su contador), **sin arrastrar**.
  - Cada tarjeta tiene «Avanzar a …», «Volver a …», «Editar» y «Quitar», que se pueden usar con el
    teclado.
  - Un formulario arriba crea ideas, y otro en un diálogo las edita (FR-016).
  - El filtro por evento es un `<select>` con los eventos de la API que ya existe.
  - **Para SC-005**, la lista se vuelve a pedir al volver a la pestaña del navegador
    (`visibilitychange`), cada 60 s mientras está visible, y después de cada cambio propio.
  - Los nombres del evento y de la campaña salen de las API de eventos y campañas que la consola ya
    usa.
- **El calendario**: un componente nuevo, `features/redes/calendario-redes.ts`, con vista de semana
  (7 columnas de lunes a domingo) y de mes (rejilla de 6 × 7).
  - Cada pieza con fecha va en su día de Lima, con su hora y el color de su formato.
  - «Sin fecha» lista las de Programado sin `publicarEn`, con «Poner fecha».
  - Se puede ir a la semana o al mes anterior y siguiente, y a «Hoy».
- **El generador**: es una función pura, `core/redes/generador.ts`, con las plantillas de
  `index.html:586-618` copiadas tal cual (ganchos por tono, cuerpo por formato y llamada a la acción
  por objetivo), y su prueba.
  - Sin datos de Meta, solo ofrece el tema libre.
  - «Guardar como idea» llama a `POST /ideas` en la etapa `GUION` con el guion.

**Rationale**: reutiliza el patrón de tablero que la consola ya tiene, sin arrastrar, que es
accesible por teclado, y deja el generador sin IA ni costo, como decidió el dueño.

**Alternatives considered**: **arrastrar con `@angular/cdk/drag-drop`.** Se descarta en esta spec:
`oportunidades-page.ts` lo evitó a propósito, y los botones bastan y son accesibles.

## R11. Tokens y contraste

**Decision**:
- **Sin colores propios del tablero.** Los colores cian, lima y rosa con fondo azul noche se
  sustituyen por los tokens de la consola, y su tema oscuro es el de la consola.
- **Colores por formato**: las tarjetas del calendario usan `--tono-1..4`.
- **Prueba de contraste**: si se añade algún par de tokens nuevo, se registra en
  `shared/ui/contraste.spec.ts`, que comprueba el contraste WCAG.

**Rationale**: el dueño pidió adaptarlo «según el diseño que también manejamos», y las reglas 40+ de
FR-004 dependen de los tokens.
