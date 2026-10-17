---

description: "Tareas de implementación: Ficha de cada publicación en Redes sociales"
---

# Tasks: Ficha de cada publicación en Redes sociales

**Input**: los documentos de diseño de `/specs/Draft/008-fichas-publicacion/`.

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts), [quickstart.md](quickstart.md)

**Tests**: se escriben **junto a cada pieza, en la misma tarea**, porque la constitución no deja
publicar si falla `./mvnw verify` o `ng test`.

**Organization**: primero el sondeo con la clave real; después lo común; después una fase por
historia, de P1 a P4 (la ficha de Instagram primero y el resumen de páginas al final, detrás de la
ficha de Facebook). Se trabaja **una tarea a la vez**: entrevista, implementación, verificación y
revisión.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: se puede hacer en paralelo, porque toca otro archivo y no depende de ninguna tarea
  pendiente.
- **[Story]**: la historia a la que pertenece, de US1 a US4.

## Rutas

| Abreviatura | Ruta |
|---|---|
| `J/` | `src/main/java/com/renaser/crm/renaser_crm/` |
| `T/` | `src/test/java/com/renaser/crm/renaser_crm/` |
| `UI/` | `crm-ui/src/app/` |
| `MIG/` | `src/main/resources/db/migration/` |

**Reglas que valen para todas las tareas:**

- **Contrato**: cada ruta nueva o cambiada se fusiona en `contracts/openapi-crm.yaml` en la misma
  tarea, desde [contracts/redes-fichas-api.yaml](contracts/redes-fichas-api.yaml).
- **Ninguna clave** (la de Meta ni la de una página) va a un archivo del repositorio, a una prueba, a
  un registro, a una incidencia ni al chat. Las pruebas usan claves inventadas: `CLAVE-DE-PRUEBA-123`
  y `CLAVE-DE-PAGINA-456`, como la 006.
- **Solo GET a Meta.** Toda prueba con un Meta simulado comprueba `method(HttpMethod.GET)` en cada
  petición.
- **Ninguna cifra inventada**: lo que Meta no da lleva su motivo, nunca un 0.
- **Lo que no se toca**: `whatsapp/` (de Edson), `agent-service/`, `deploy/actualizar-desde-ecr.sh` y
  la lista de métricas del Resumen de Instagram de la 006 (research R13).
- **Git lo hace Andy**: ninguna tarea hace commits, ramas ni PR.
- **Antes de correr pruebas con `@PostgresDisponible`**, respaldar la base local: la vacían.
- **Tareas sin [P] entre sí**: las que tocan `J/redes/web/RedesAdminController.java`,
  `J/redes/aplicacion/CacheRedes.java`, `UI/features/redes/redes-page.ts` o
  `UI/core/redes/redes-api.ts`, porque comparten archivo.

## Resumen de fases

| Fase | Tareas | Finalidad |
|---|---|---|
| 1. Sondeo con la clave real | T001–T008 | Confirmar con llamadas GET lo que la documentación no basta para saber (V1–V16) |
| 2. Foundational | T009–T016 | Cliente GET único, regla de solo lectura, tabla de copias, tipos de la ficha, caché y formato |
| 3. US1 Ficha de Instagram (P1) 🎯 MVP | T017–T026 | La ficha en el panel, con el lector real y el falso |
| 4. US2 Páginas y su Contenido (P2) | T027–T034 | Permisos, páginas en el selector y sus 25 publicaciones |
| 5. US3 Ficha de Facebook (P3) | T035–T040 | La ficha de una publicación de una página |
| 6. US4 Resumen de una página (P4) | T041–T047 | El Resumen con una página elegida (tercera ronda) |
| 7. Polish | T048–T052 | Claves, e2e, documentación, todas las pruebas y la revisión visual final |
| 8. Fusión y despliegue | T053–T056 | Número de la migración, respaldo, clave en producción y validación real |

---

## Phase 1: Sondeo con la clave real (bloquea la interpretación de respuestas)

**Purpose**: research R0. Se hace **cuando exista la clave nueva** del usuario del sistema. Todas
las llamadas son GET y se hacen como dice [quickstart.md §1](quickstart.md#1-sondeo-con-la-clave-real):
la clave con `read -rs`, pasada a `curl` por la entrada estándar, nunca impresa. Cada resultado se
apunta en la tabla «Resultados de las llamadas reales» de `research.md`, **solo con lo que se vio**.

**⚠️ CRITICAL**: T018, T029, T036 y T042 no empiezan hasta que T008 esté cerrada. Las fases 2 y
las partes de la consola sí pueden avanzar antes.

- [X] T001 **Los permisos de la clave nueva** (V1 y V16): con `debug_token`, apuntar en
  `specs/Draft/008-fichas-publicacion/research.md` la lista `scopes`, si vence, si están los de lectura de
  la spec, si trae `instagram_content_publish`, `pages_manage_posts` y `ads_read` (R1), y si conserva
  los de las conversaciones de Instagram de la 006. Comprobar que `me/accounts` lee Paraíso Renaser
  y Renaser Experience. **Lo hace quien tenga la clave en su terminal (el dueño o Andy con él).**

  **Hecho el 12/10.** Válida, no vence, 12 scopes (con los de publicar y `ads_read`, y con `instagram_manage_messages`). Paraíso de Renaser sí; Renaser Experience no sale. Resultados en research.md (V1, V16).
- [X] T002 **Las páginas y Klein Merma** (V2 y V11): `GET /me/accounts?fields=id,name,tasks,picture{url}`.
  Apuntar qué páginas salen, si Klein Merma está y con `ANALYZE`, y si Meta da `tasks` y `picture`
  con la clave del usuario del sistema. Si Klein Merma no está, avisar al dueño (pregunta 5 del plan).

  **Hecho el 12/10.** 5 páginas con `tasks` y `picture`; Klein Merma con ANALYZE. Sin pregunta 5 (V2, V11).
- [X] T003 **Instagram por publicación** (V9 y V10): en un post, un carrusel y un reel, un grupo de
  métricas por llamada según research R6. Apuntar qué grupo responde en la v26.0 (`reposts`,
  `reels_skip_rate`, `profile_activity` con `action_type`, `total_*`, `facebook_views`,
  `crossposted_views`), el error que da `follows` en un reel, si el objeto trae `owner`, y si
  `like_count` falta con los me gusta ocultos.

  **Hecho el 12/10.** Imagen, carrusel y reel de escuela_renaser y renaser.consulting (V9, V10). `facebook_views` y `crossposted_views` dan «Fatal» 2207086 cuando no aplica.
- [X] T004 **Facebook, las publicaciones de una página** (V6, V7 y V8): `/{pagina}/posts` y
  `/{pagina}/published_posts`, primero con la clave del usuario del sistema y, si Meta lo pide, con
  la de la página. Apuntar qué arista sirve, si hace falta `pages_read_user_content` (si se puede
  probar con una clave temporal sin él), si salen los reels, cómo se marca una compartida
  (`parent_id`, `status_type`), si `shares` falta cuando es cero, y el mapeo de `attachments` a
  FOTO/VIDEO/REEL/ENLACE/TEXTO.

  **Hecho el 12/10.** Las dos aristas piden la clave de la página; ningún reel como tipo propio; `shares` ausente cuando es 0; ninguna compartida con `parent_id` (V6–V8).
- [X] T005 **Facebook, las cifras de una publicación** (V3, V4 y V5): `post_clicks_by_type` en una
  publicación con enlace (los nombres de los tipos), `post_media_view` con `is_from_followers` y con
  `is_from_ads`, `post_total_media_view_unique`, los de video, y el error de `post_impressions`.

  **Hecho el 12/10, salvo el tipo de clic en el enlace** (V3): no hay publicaciones con enlace en estas páginas. `post_total_media_view_unique` hay que pedirlo con `period=lifetime` (V4, V5, V13).
- [X] T006 **Facebook, el resumen de la página** (V12 y V13): con `period=day` y 60 días, un grupo por
  llamada, `page_media_view`, `page_post_engagements`, `page_views_total`, `page_video_views`,
  `page_video_view_time`, `page_total_actions`, `page_daily_follows_unique`,
  `page_daily_unfollows_unique` y `page_actions_post_reactions_total`; y
  `page_total_media_view_unique` con `week` y `days_28`, y los desgloses de `page_media_view`.
  Apuntar qué responde, la forma (por día, por tipo) y qué clave hace falta.

  **Hecho el 12/10.** Todo responde con la clave de la página, en 60 días, `week` y `days_28` (V12, V13).
- [X] T007 **Facebook, seguidores y retiradas** (V14 y V15): `page_follows_country`, el campo
  `followers_count`, y el error de `page_fans`, `page_impressions` y `page_impressions_unique`.

  **Hecho el 12/10.** `followers_count` sí; `page_follows_country` responde vacío; las retiradas dan error 100 (V14, V15).
- [X] T008 **Cerrar el sondeo**: con la tabla completa, corregir lo que no coincida en
  `specs/Draft/008-fichas-publicacion/data-model.md`, `contracts/redes-fichas-api.yaml` y `research.md`
  (R5, R6, R9, R12): la arista de publicaciones, el tipo de «clics en el enlace», si `shares` ausente
  es 0, si hace falta la clave de página, la lista de `PermisosFacebook` y qué grupos se piden.
  Revisarlo con el dueño. **Puerta**: sin esto cerrado no empiezan T018, T029, T036 ni T042.

  **Hecho el 12/10.** Con las decisiones del dueño del 12/10 (cuarta ronda en la spec):
  - **Facebook**: la clave de la página es obligatoria para `/posts`, las estadísticas de las
    publicaciones y las de la página; la arista es `/{pagina}/posts`; `post_total_media_view_unique`
    con `period=lifetime` y se toma la entrada `lifetime`; el público con `"1"`/`"0"`; compartidos
    ausentes = 0; «Clics» = `post_clicks` y «Clics en el enlace» con el motivo nuevo
    `SIN_CONFIRMAR` (V3 abierta); tipos por adjunto, con `EVENTO` y `OTRO` nuevos; un 190 con
    subcódigo 2069032 no es clave vencida (R3, R9).
  - **Instagram**: perfil y acciones no se piden en reels (`TIPO`); el «Fatal» 2207086 de
    `facebook_views` es el motivo nuevo `SIN_DATO`, no `FALLO_META`; `crossposted_views` no se pide;
    `reels_skip_rate` es un porcentaje (R6).
  - **Resumen de página**: todo confirmado con la clave de la página; reacciones `{}` no suman;
    seguidores por país vacíos → `SIN_DATO` («Meta no da este dato para esta página»); `fan_count`
    no se usa (R12).
  - **Permisos de Facebook**: `pages_show_list`, `pages_read_engagement`, `read_insights` y
    `pages_read_user_content` (R5). La clave de producción no tiene `read_insights` ni
    `pages_read_user_content`: T055 sigue igual.
  - **Plan**: migración V28 sí; espectadores de 30 días «No disponible»; preguntas 5 y 6 resueltas.
  - Cambiados: `spec.md` (Clarifications, FR-005, FR-021, FR-032, historia 4 E6, supuestos y
    anexo), `research.md` (R0, R1, R3, R4, R5, R6, R9, R12 y «Cierre del sondeo»), `data-model.md`,
    `contracts/redes-fichas-api.yaml` (0.8.1: `SIN_DATO`, `SIN_CONFIRMAR`, `TipoFacebook`) y
    `plan.md` (preguntas abiertas).

**Checkpoint**: lo que el código va a interpretar está visto en una respuesta real.

---

## Phase 2: Foundational

**Purpose**: lo que necesitan todas las historias.

**⚠️ CRITICAL**: ninguna historia empieza sin esta fase.

- [X] T009 **Registrar las pruebas de partida** en `008-fichas-publicacion`: respaldar la base
  local, correr `DATABASE_URL='jdbc:postgresql://localhost:1/nada' ./mvnw -q clean verify` y
  `cd crm-ui && npx ng test --watch=false`, contar solo los informes de esta ejecución y anotar los
  totales aquí. Si algo falla, se para y se avisa al dueño.

  **Hecho el 12/10.** Sin respaldo de la base local: el verify usa `DATABASE_URL` de mentira
  (`localhost:1`), así que las pruebas con `@PostgresDisponible` se saltan y no tocan la base de
  desarrollo. Partida, contando solo los informes de esta ejecución: **surefire 93 suites, 675 pruebas;
  failsafe 64 suites, 389 pruebas (38 saltadas, las de Postgres)**, ninguna falla. Consola: **91
  archivos, 817 pruebas**, todas en verde. `crm-ui/node_modules` es un enlace al de `crm/crm-ui`
  (mismo `package-lock.json`).
- [X] T010 **`ClienteGraphMeta`** (research R3) en `J/redes/infraestructura/ClienteGraphMeta.java`:
  sacar de `LectorInstagramMeta` la llamada GET con `Authorization: Bearer`, los reintentos (4, 17,
  32, 613 **y 80001**), el 190, `borrar()` y `clavePagina()`; añadir el 100/33 como
  `J/redes/aplicacion/PublicacionNoExiste.java` cuando la llamada lo pida. `LectorInstagramMeta` pasa
  a usarlo **sin cambiar su comportamiento ni su lista de métricas**.
  - **Pruebas**: `T/redes/infraestructura/ClienteGraphMetaTest.java` (solo GET, clave en la cabecera
    y nunca en la URL salvo `debug_token`, reintentos con 80001, 100/33, `borrar` de las dos claves en
    excepciones y en la salida capturada). `LectorInstagramMetaTest` pasa **sin tocarlo** (salvo
    imports).

  **Hecho el 12/10.** `ClienteGraphMeta` hace el GET, los reintentos (con 80001), el 190, `borrar()`,
  `clavePagina()`, `depurarClave()` (`debug_token`) y `getPublicacion()` (el 100/33 →
  `PublicacionNoExiste`, nuevo en `aplicacion`). Además, según T008: el 190 con subcódigo 2069032
  («pide la clave de la página») es `NoDisponible`, no clave vencida, y `FalloMeta.NoDisponible`
  lleva `codigoMeta` y `subcodigoMeta` (para el «Fatal» 2207086 de T018). `RedesConfig` crea un bean
  `ClienteGraphMeta` (`paraMeta()`, con los tiempos de la 006) y se lo pasa al lector; el lector
  conserva el constructor de la 006 para sus pruebas. `LectorInstagramMetaTest` pasa sin tocarlo
  (12/12). Único cambio visible: si Meta no da la clave de una página, el motivo de las
  conversaciones dice eso en vez de «falta la clave de Meta». 19 pruebas en `ClienteGraphMetaTest`.
- [X] T011 [P] **La regla de solo lectura** (research R1) en `T/redes/SoloLecturaMetaTest.java`, con
  ArchUnit (ya en el classpath por `spring-modulith-core`; si no compilara, avisar antes de añadir
  nada al `pom.xml`): en `..redes..`, solo `ClienteGraphMeta` usa `RestClient`, `RestTemplate`,
  `WebClient` o `java.net.http.HttpClient`, y no llama a `post`, `put`, `patch`, `delete` ni
  `method`. Comprobar que la regla falla con una clase de prueba que haga un POST.

  **Hecho el 12/10.** ArchUnit 1.4.2 compila sin tocar el `pom.xml`. «Usar» es llamar a un método o
  constructor, o leer un campo, de `RestClient`, `RestTemplate`, `WebClient`, `java.net.http`,
  `HttpURLConnection` o `org.springframework.http.client`: el constructor de la 006 del lector recibe
  un `RestClient` solo para pasárselo a `ClienteGraphMeta`. La segunda regla prohíbe además
  `postFor*`, `patchForObject`, `exchange` y `execute` de `RestTemplate` (el `exchange` de
  `RestClient` lee la respuesta del GET y se permite). 4 pruebas: las dos reglas sobre `redes`, y que
  fallan con una clase que hace POST y con otra que usa `java.net.http`, y dejan pasar un GET.
- [X] T012 [P] **La tabla de copias** (research R4): `MIG/V26__redes_copia_detalle.sql` (**número
  provisional**, lo fija T053; comentario de cabecera como el de `V20`), `J/redes/dominio/CopiaDetalle.java`
  y `CopiaDetalleRepository.java`, y `redes_copia_detalle` en `PruebaDeIntegracion.TABLAS`.
  - **Pruebas**: `T/redes/MigracionRedesDetalleIT.java`: las cinco familias de clave pasan el CHECK,
    otra no, y `redes_copia` no cambió.

  **Hecho el 12/10.** `V26__redes_copia_detalle.sql` (número provisional, cabecera como la de V20),
  `CopiaDetalle`, `CopiaDetalleRepository` y `redes_copia_detalle` en `PruebaDeIntegracion.TABLAS`.
  `MigracionRedesDetalleIT`: 12 pruebas sobre H2. **Ojo**: si se arranca el backend `dev` desde esta
  rama contra la base local, Flyway aplicará V28 allí (y luego habrá que renumerarla en T053).
- [X] T013 [P] **Los tipos de la ficha** (data-model) en `J/redes/aplicacion/FichaPublicacion.java`:
  `Cifra` (valor **o** motivo, con fábricas `de(valor)` y `noDisponible(motivo, detalle)`), `Motivo`,
  `Desglose`, `Medio`, `AvisoFicha`, `FichaInstagram` y `FichaFacebook`, con `comoCopia(motivo)`.
  - **Pruebas**: `T/redes/aplicacion/FichaPublicacionTest.java`: la invariante de `Cifra`, y que una
    ficha va y vuelve por Jackson igual (es lo que guarda la copia).

  **Hecho el 12/10.** `FichaPublicacion` es una interfaz sellada con las dos fichas, y `tieneFalloMeta()`
  para R8. `Motivo` incluye `SIN_DATO` y `SIN_CONFIRMAR` (T008); `TipoFacebook` (con `EVENTO` y
  `OTRO`), `Parte`, `Publico` (lo reutilizará `ResumenPagina`) y los bloques de cada ficha. Fábricas:
  `Cifra.de`, `noDisponible`, `deOSino` y `organicoYPromocion` (FR-015). Los números se normalizan
  (`Long` los enteros, `Double` los decimales) para que la copia vuelva igual. 10 pruebas, con un
  `ObjectMapper` `non_null` como el de la aplicación.
- [X] T014 **La caché ampliada** (research R8) en `J/redes/aplicacion/CacheRedes.java` (depende de
  T012 y T013): la tabla de cada clave en un solo método (`cuentas` y `resumen:{dígitos}:` a
  `redes_copia`; el resto a `redes_copia_detalle`), la ficha parcial que no pisa una copia completa y
  la limpieza de entradas caducadas.
  - **Pruebas**: `T/redes/aplicacion/CacheRedesTest.java`: las de la 006 siguen en verde, más la tabla
    de cada clave, la ficha parcial y la limpieza.

  **Hecho el 12/10.** `tablaDe(clave)` decide la tabla; `ficha(clave, actualizar, tipo, calcular)`
  para `ficha:ig:` y `ficha:fb:`; `obtener()` pasa a ser del paquete para los servicios de la 008; la
  ficha con `FALLO_META` no pisa una copia (sí se guarda si no había); al empezar un cálculo se
  quitan las entradas caducadas. `PublicacionNoExiste` sube sin copia. `CacheRedesTest`: las 8 de la
  006 más 6.
- [X] T015 [P] **Las métricas retiradas** en `J/redes/aplicacion/MetricasRetiradas.java`, con la lista
  del anexo de la spec (Instagram y Facebook, página y publicación).
  - **Pruebas**: `T/redes/MetricasRetiradasTest.java`: ninguna métrica que pide `LectorInstagramMeta`
    está retirada, **salvo la excepción escrita** de `profile_views` y `website_clicks` del Resumen de
    la 006 (research R13). Las historias 2 a 4 la amplían con `LectorFacebookMeta` (SC-010).

  **Hecho el 12/10.** La lista de Instagram incluye `profile_views` y `website_clicks` (R13), así que la
  excepción queda escrita en la prueba y la prueba exige que sigan siendo las únicas: el día que se
  quiten del Resumen de la 006, falla y pide borrar la excepción. Las familias de página van como
  prefijos (`page_impressions*`, `page_fans*`…). La prueba recorre todas las lecturas de
  `LectorInstagramMeta` contra un Meta simulado y apunta las métricas pedidas (y que todo fue GET).
- [X] T016 [P] **El formato de la ficha** en `UI/core/redes/ficha.ts`: el texto de «No disponible»
  por motivo (data-model), los tiempos de milisegundos a «12 s» o «3 min 20 s» en es-PE, el aviso de
  menos de 48 horas con `publicadaEn` y la hora actual, y la fecha y hora de publicación en Lima.
  - **Pruebas**: `UI/core/redes/ficha.spec.ts`.

  **Hecho el 12/10.** `textoNoDisponible(motivo, {red, ambito, detalle})` (con `SIN_DATO` de
  publicación o de página), `textoDeCifra(cifra, unidad)`, `tiempoLegible(ms)` («7.4 s», «12 s»,
  «3 min 20 s», «2 h 5 min»), `menosDe48Horas` y `avisoMenosDe48Horas`, y `fechaDePublicacion`
  («1 de octubre de 2026 a las 7:30 a. m.», en Lima). Los tipos `Motivo` y `Cifra` ya están en
  `redes-api.ts`; T021 añade el resto allí mismo. 15 pruebas.

**Checkpoint**: un solo cliente GET vigilado, la tabla de copias y los tipos comunes.

**Pruebas al cerrar la fase 2 (12/10)**, solo los informes de esa ejecución: surefire 97 suites, 716
pruebas (+41); failsafe 65 suites, 401 pruebas (+12; 38 saltadas, las de Postgres); consola 92
archivos, 832 pruebas (+15). Ninguna falla.

---

## Phase 3: User Story 1 - Ver la ficha de una publicación de Instagram (Priority: P1) 🎯 MVP

**Goal**: tocar una publicación de Instagram en Contenido abre su ficha a la derecha, con lo que
Meta da para su tipo.

**Independent Test**: con los lectores falsos, abrir un post, el carrusel y un reel (quickstart
§3.1). Con la clave real, comparar las cifras con Meta (quickstart §4).

- [X] T017 [US1] **El puerto y el falso**: `ficha(igId, mediaId)` en
  `J/redes/aplicacion/LectorInstagram.java`, y en `J/redes/infraestructura/LectorInstagramFalso.java`
  las fichas de sus publicaciones: un post, un carrusel con tres imágenes, un reel, uno con me gusta
  ocultos, la antigua sin métricas y una borrada (`PublicacionNoExiste`); con `simular()` para Meta
  caída.
  - **Pruebas**: `T/redes/infraestructura/LectorInstagramFalsoTest.java`.

  **Hecho el 12/10.** `ficha(igId, mediaId)` en el puerto (no rellena `usuario`: lo pone el servicio).
  El falso da la ficha de cada publicación de su lista, con las cifras de su fila: `uno-1` reel (también
  en Facebook), `uno-2` carrusel de tres imágenes, `uno-3` post promocionado (FR-015) y en Facebook,
  `uno-7` me gusta ocultos, `uno-11` **borrada** (sale en la lista, pero da `PublicacionNoExiste`) y
  `uno-12` la antigua; un id de la otra cuenta es 404. Imágenes SVG en URL `data:` (`dev` no sale a
  internet). Con la decisión del dueño del 12/10, `vistasEnFacebook` pasa de `reproduccion` a
  `resumen` en `FichaPublicacion` (y en sus dos pruebas). 6 pruebas nuevas en `LectorInstagramFalsoTest`.
- [X] T018 [US1] **La ficha real** en `J/redes/infraestructura/LectorInstagramMeta.java` (depende de
  T008 y T010), según research R6 y lo apuntado en T003: el objeto y los grupos de métricas por tipo,
  5 a la vez; `TIPO` para lo que no vale (perfil y acciones en reels, sin pedirlos); `SIN_DATO` para
  el «Fatal» 2207086 de `facebook_views`; `FALLO_META` por grupo; `ANTIGUEDAD`; me gusta ocultos;
  promoción (FR-015); `owner` distinto → 404.
  - **Pruebas**: `T/redes/infraestructura/LectorInstagramMetaFichaTest.java` con
    `MockRestServiceServer`: post, carrusel y reel; un grupo que falla; la antigua; la de otra cuenta;
    la borrada; solo GET; la clave ni en la URL ni en la salida. Añadir sus métricas a
    `MetricasRetiradasTest`.

  **Hecho el 12/10.** Objeto con `getPublicacion` (100/33 → `PublicacionNoExiste`), `owner` distinto o
  ausente → 404, y 8 grupos (`LectorInstagramMeta.Grupo`) a la vez, 5 como mucho: base, reposts,
  perfil y acciones (no en reels: `TIPO`), reproducción y saltado (solo reels), `facebook_views` (en
  **todos** los tipos, decisión del dueño; el «Fatal» -1/2207086 es `SIN_DATO`) y promoción (si
  falla, solo el orgánico). Acciones con la clave en minúsculas (`bio_link_clicked`…). `ANTIGUEDAD`:
  subcódigo 2108006, su mensaje, o más de dos años (con un `Clock`; **no visto en el sondeo**). Una
  clave inválida en un grupo tumba la ficha. 7 pruebas en `LectorInstagramMetaFichaTest`;
  `MetricasRetiradasTest` recorre la ficha de un reel y de una imagen.
- [X] T019 [US1] **El servicio** en `J/redes/aplicacion/FichasDePublicacion.java`: valida `igId` y
  `mediaId` (400), que la cuenta está entre las que lee la clave (404), y pide la ficha por
  `CacheRedes` con la clave `ficha:ig:{mediaId}`.
  - **Pruebas**: `T/redes/aplicacion/FichasDePublicacionTest.java`.

  **Hecho el 12/10.** `fichaInstagram(igId, mediaId, actualizar)`: 400 con `IllegalArgumentException`,
  la cuenta se busca en `cache.cuentas(false)` (sin otra llamada a Meta) y la ficha va por
  `cache.ficha("ficha:ig:" + mediaId, …)` con el `usuario` de la cuenta. Como la clave de la caché no
  lleva la cuenta, la ficha que sale de ella se vuelve a comprobar (404 si es de otra). 6 pruebas.
- [X] T020 [US1] **La ruta** `GET /api/admin/redes/cuentas/{igId}/publicaciones/{mediaId}` en
  `J/redes/web/RedesAdminController.java`, y `PUBLICACION_NO_EXISTE` (404) en `ManejadorRedes.java`.
  Fusionar la ruta y los esquemas en `contracts/openapi-crm.yaml`.
  - **Pruebas**: `T/redes/RedesAdminIT.java`: 400, 404 (cuenta ajena, otra cuenta, borrada), la caché y
    `actualizar`, la copia cuando Meta falla, 502 y 503 sin copia, y que la respuesta no lleva la
    clave.

  **Hecho el 12/10.** `GET /api/admin/redes/cuentas/{igId}/publicaciones/{mediaId}?actualizar=` en
  `RedesAdminController` (por `FichasDePublicacion`), y `PublicacionNoExiste` → 404
  `application/problem+json` con `codigo: PUBLICACION_NO_EXISTE` en `ManejadorRedes`; la cuenta ajena y
  la publicación de otra cuenta son el 404 del manejador global, sin `codigo`. Fusionados en
  `contracts/openapi-crm.yaml` la ruta y `Motivo`, `Cifra`, `Desglose`, `Medio`, `AvisoFicha`,
  `Procedencia` y `FichaInstagram`, más `status` y `PUBLICACION_NO_EXISTE` en `ProblemaRedes`. No hace
  falta `npm run api:gen`: la consola escribe a mano los tipos de `redes` (los de la 006 tampoco están
  en `core/api`). 5 pruebas nuevas en `RedesAdminIT`.
- [X] T021 [P] [US1] **La API de la consola**: en `UI/core/redes/redes-api.ts`, los tipos `Cifra`,
  `Motivo`, `Desglose`, `Medio`, `FichaInstagram` y `fichaInstagram(igId, mediaId, actualizar)`, y
  `PUBLICACION_NO_EXISTE` en `avisoDeError`.
  - **Pruebas**: `UI/core/redes/redes-api.spec.ts`.

  **Hecho el 12/10.** Además de los tipos pedidos, `AvisoFicha` y `FichaInstagram` con
  `resumen.vistasEnFacebook` (decisión del dueño del 12/10: en imágenes, carruseles y reels) y
  `reproduccion` sin ella. `fichaInstagram()` codifica los ids en la ruta. `PUBLICACION_NO_EXISTE`
  dice «Esta publicación ya no existe en la red o la clave ya no puede leerla» (R7). 3 pruebas más.
- [X] T022 [P] [US1] **La vista previa** en `UI/features/redes/vista-previa-publicacion.ts`: el texto
  completo como texto (un `<b>` se ve tal cual), la imagen o la miniatura con
  `referrerpolicy="no-referrer"`, el carrusel una a una con «Anterior» y «Siguiente» de 40/44 px y
  «Imagen 2 de 3», «Imagen no disponible» si no carga o si Meta no la da, y «Ver publicación en
  Instagram/Facebook» en otra pestaña.
  - **Pruebas**: `UI/features/redes/vista-previa-publicacion.spec.ts`.

  **Hecho el 12/10.** `VistaPreviaPublicacion` (`red`, `medios`, `texto`, `enlace`): la miniatura en
  los videos con la marca «Video», el texto con sus saltos de línea, «Anterior» y «Siguiente» con
  `aria-disabled` en los extremos (no pierden el foco), «Imagen 2 de 3» anunciada con `aria-live`, y
  al cambiar de publicación vuelve a la primera y olvida las imágenes que fallaron. 6 pruebas.
- [X] T023 [US1] **La ficha de Instagram** en `UI/features/redes/ficha-instagram.ts` (depende de T016
  y T021): resumen, interacciones, perfil con las acciones por tipo, reproducción solo en reels, los
  dos valores con promoción (FR-015), los avisos y la línea de lo que Meta no da (FR-006), en listas
  `<dl>`.
  - **Pruebas**: `UI/features/redes/ficha-instagram.spec.ts`: post, carrusel, reel («No disponible
    para este tipo»), me gusta ocultos y antigua. Ninguna cifra nula sale como 0.

  **Hecho el 12/10.** `FichaInstagramVista`: los avisos del servidor arriba (sus textos, en
  `textoAvisoFicha()` de `core/redes/ficha.ts`, que reutilizará Facebook); el resumen en mosaico con
  «Visualizaciones en Facebook» en todos los tipos (decisión del dueño del 12/10); interacciones,
  perfil con «Lo que hicieron en el perfil después de verla» (un tipo nuevo de Meta sale con su
  nombre); reproducción solo si el servidor la manda; la vista previa y la línea de FR-006. Con
  promoción: «3,000 sin promoción · 4,500 con la promoción». 11 pruebas (+1 en `ficha.spec.ts`).
- [X] T024 [US1] **El panel** en `UI/features/redes/ficha-publicacion.ts`: un `<aside>` no modal con
  su título (formato, fecha y hora en Lima, cuenta), «Cerrar», «Actualizar», la hora de lectura, el
  aviso de 48 horas, el de copia, el de error y el estado de carga. Al abrirse, el foco va al título;
  Escape cierra.
  - **Pruebas**: `UI/features/redes/ficha-publicacion.spec.ts`.

  **Hecho el 12/10.** `FichaPublicacion` (`igId`, `publicacion`, `usuario`; emite `cerrar`): pide la
  ficha al abrirse y al cambiar de fila (la última petición manda), título «Post de @cuenta» con
  «Publicada el …» en Lima, «Datos de Meta del …» anunciado con `role="status"`, avisos de 48 horas,
  de copia y de error (`role="alert"`, también la publicación borrada), y esqueleto mientras lee.
  «Actualizar» usa `aria-disabled` para no perder el foco. Desde 1366 px va fijo (`sticky`) junto a
  la lista; por debajo, `fixed` a la derecha y a todo el alto, de hasta 30 rem. 11 pruebas.
- [X] T025 [US1] **Las filas que abren la ficha** en `UI/features/redes/contenido-redes.ts`: el texto
  pasa a ser un `<button>` (con `id` estable) que emite `abrir`, con `aria-current` en la elegida; ya
  no es un enlace a Instagram (FR-001, sustituye a la 006 H2 E3).
  - **Pruebas**: `UI/features/redes/contenido-redes.spec.ts` (se cambia la expectativa del enlace).

  **Hecho el 12/10.** El botón tiene `id="ficha-fila-{id}"` (`idFila()`), `aria-label` «{texto} (abre
  su ficha)» y `aria-current="true"` en la elegida, que además lleva fondo del acento y una raya a la
  izquierda. Tocar cualquier parte de la fila también la abre. Input `elegida` y output `abrir`. La
  prueba del enlace a Instagram se sustituyó por la del botón (con el comentario de la 006 H2 E3) y
  se añadió la de `aria-current` sin volver a pintar las filas. Ningún flujo de Maestro usaba el
  enlace. 7 pruebas (+1).
- [X] T026 [US1] **La página con el panel** en `UI/features/redes/redes-page.ts`: Contenido a dos
  columnas desde 1366 px, el panel encima por debajo; tocar otra fila cambia la ficha; al cerrar, el
  foco vuelve al botón de la fila; la lista no se vuelve a pintar ni pierde el desplazamiento
  (SC-004).
  - **Pruebas**: `UI/features/redes/redes-page.spec.ts`: abrir, cambiar, cerrar con Escape y foco de
    vuelta.

  **Hecho el 12/10.** `abierta` guarda la cuenta y la fila; `abrirFicha()` la abre o la cambia y
  `cerrarFicha()` la cierra y devuelve el foco a `#ficha-fila-{id}`. Escape cierra desde el panel y
  también desde la lista. Cambiar de cuenta o salir de Contenido cierra la ficha (así no se lleva el
  foco al volver). La lista vive siempre en el mismo contenedor, así que abrir la ficha no la vuelve
  a pintar. 5 pruebas más (abrir, cambiar, Escape, «Cerrar» y Escape desde la lista, cuenta y
  pestaña). Fase 3 en la consola: **95 archivos, 870 pruebas** (+3 y +38), todas en verde; `ng
  build` sin avisos nuevos (los 3 de presupuesto de siempre).

**Checkpoint**: la historia 1 se puede enseñar al dueño con los falsos y, con la clave, en
producción.

---

## Phase 4: User Story 2 - Conectar las páginas de Facebook y ver su contenido (Priority: P2)

**Goal**: el selector enseña las páginas que la clave lee, agrupadas por red, y Contenido enseña sus
25 publicaciones. Si faltan permisos, se dice cuáles.

**Independent Test**: con los falsos, elegir «Página de prueba uno» y ver su Contenido; en modo
«faltan permisos de Facebook», ver el aviso con los nombres e Instagram funcionando (quickstart
§3.2).

- [X] T027 [US2] **Los permisos** (research R5): `EstadoClave` gana `permisos` en
  `J/redes/aplicacion/LectorInstagram.java`; `LectorInstagramMeta.estadoClave()` lee `data.scopes`;
  el falso los simula; `J/redes/aplicacion/PermisosFacebook.java` tiene la lista que dejó T008; `GET
  /estado` devuelve `permisos` y `faltanFacebook`. Fusionar `/estado` en `contracts/openapi-crm.yaml`.
  - **Pruebas**: `ClienteGraphMetaTest`/`LectorInstagramMetaTest` (los `scopes`, sin la clave),
    `T/redes/aplicacion/PermisosFacebookTest.java` y `RedesAdminIT` (`/estado`).

  **Hecho el 13/10.** `EstadoClave(clave, venceEn, permisos)`: los nombres de `data.scopes`, nulos si
  la clave falta, no vale o Meta no da la lista. `PermisosFacebook.faltan(permisos)` devuelve, en su
  orden, los de `pages_show_list`, `pages_read_engagement`, `read_insights` y `pages_read_user_content`
  que faltan; con permisos nulos, ninguno (ya avisa el estado de la clave). `/estado` lleva `permisos`
  y `faltanFacebook` (siempre una lista). El falso de Instagram da los 12 de la clave nueva y, con
  `Fallo.FALTAN_PERMISOS_FACEBOOK`, los 7 de la de producción: faltan exactamente `read_insights` y
  `pages_read_user_content`. La prueba de los `scopes` va en `LectorInstagramMetaTest`. 4 + 1 + 1
  pruebas unitarias y 1 en `RedesAdminIT`.
- [X] T028 [US2] **El puerto de Facebook y su falso**: `J/redes/aplicacion/LectorFacebook.java` con
  `paginas()` y `publicaciones(paginaId)` y sus tipos; `J/redes/infraestructura/LectorFacebookFalso.java`
  con dos páginas **ficticias** (una sin ANALYZE) y publicaciones de cada tipo, ids `{paginaId}_{n}`,
  y `simular()` para «faltan permisos» y «Meta caída»; los dos lectores de Facebook en
  `RedesConfig.java` por `renaser.redes.modo`.
  - **Pruebas**: `T/redes/infraestructura/LectorFacebookFalsoTest.java` y `RedesConfigTest.java`.

  **Hecho el 13/10.** El puerto queda `publicaciones(paginaId, conEstadisticas)`: el servicio sabe si la
  página tiene ANALYZE y así el lector real no pide estadísticas que Meta negaría. «Página de prueba
  uno» (con ANALYZE) y «Página de prueba dos» (sin ANALYZE) usan los ids de las páginas del falso de
  Instagram y una foto SVG en URL `data:`. La uno tiene 12 publicaciones: foto de menos de 48 horas,
  álbum, dos videos (uno con menos de 100 espectadores), enlace, texto (con `<b>`), evento, una
  compartida, reel, otra, portada y una sin cifras. La dos tiene 3, solo con las cifras del objeto.
  `simular()` cubre `FALTAN_PERMISOS` (código 200), `CLAVE_INVALIDA` y `META_CAIDA`. En `RedesConfig`
  hay falso o real según el modo, y los dos lectores reales comparten el `ClienteGraphMeta`. 5 pruebas
  en `LectorFacebookFalsoTest` y 1 más en `RedesConfigTest`.
- [X] T029 [US2] **Las páginas y sus publicaciones reales** en
  `J/redes/infraestructura/LectorFacebookMeta.java` (depende de T008 y T010), según research R9 y lo
  apuntado en T002 y T004: `me/accounts` **sin** `access_token`, `/{pagina}/posts` **con la clave de
  la página** (T008), 5 a la vez, compartidas, tipos por adjunto (research R9) y compartidos ausentes
  = 0.
  - **Pruebas**: `T/redes/infraestructura/LectorFacebookMetaTest.java`: solo GET, ninguna clave en la
    URL ni en la salida, ANALYZE, compartida, `shares` según T008. Ampliar `MetricasRetiradasTest`.

  **Hecho el 13/10.** Pide `me/accounts?fields=id,name,tasks,picture{url}&limit=100` con la clave del
  usuario del sistema y **sin** `access_token`. La clave de cada página se pide con
  `ClienteGraphMeta.clavePagina()` (`GET /{pagina}?fields=access_token`, research R3) y solo vive en la
  variable local de la lectura. `/{pagina}/posts?limit=25` va con esa clave, y luego, de cada
  publicación, `post_media_view,post_total_media_view_unique,post_clicks` con `period=lifetime`, 5 a
  la vez, tomando la entrada `lifetime` y nunca la `day`. La compartida (`parent_id`) y las páginas
  sin ANALYZE no piden estadísticas. Si las cifras de una publicación fallan, sale sin ellas; un 190
  tumba la lista. Las reacciones y comentarios vienen de `summary.total_count`, y `shares` ausente
  cuenta como 0. Tipos según R9: nunca REEL. 7 pruebas en `LectorFacebookMetaTest`, con la clave de la
  página buscada en la URL, la excepción, la salida y el JSON. `MetricasRetiradasTest` recorre las
  páginas y la lista.
- [X] T030 [US2] **El servicio de páginas** en `J/redes/aplicacion/PaginasDeFacebook.java`: lista
  vacía con `faltanFacebook` si faltan permisos, la página tiene que estar entre las que lee la clave
  (404), y la caché con `paginas` y `publicaciones:fb:{paginaId}`.
  - **Pruebas**: `T/redes/aplicacion/PaginasDeFacebookTest.java`.

  **Hecho el 13/10.** `paginas(actualizar)` mira primero `faltanFacebook` con el estado de la caché
  (`actualizar` lo vuelve a pedir). Si falta algún permiso, devuelve la lista vacía, sin llamar a Meta y
  sin copia. Si el estado no se pudo leer, intenta la lectura y usa la copia si hace falta.
  `publicaciones(paginaId, actualizar)` responde 400 sin dígitos y 404 si la página no está en la
  lista de la caché (o faltan permisos), y pide las estadísticas salvo si `puedeVerEstadisticas` es
  `false`. `pagina(paginaId)` queda pública para T037 y T043. Los records `Paginas` y
  `PublicacionesPagina` (con `comoCopia`) viven en el servicio y van a la caché con las claves
  `paginas` y `publicaciones:fb:{paginaId}` (`redes_copia_detalle`). `CacheRedes` no cambia. 7 pruebas.
- [X] T031 [US2] **Las rutas** `GET /api/admin/redes/paginas` y
  `GET /api/admin/redes/paginas/{paginaId}/publicaciones` en `RedesAdminController.java`. Fusionarlas
  en `contracts/openapi-crm.yaml`.
  - **Pruebas**: `RedesAdminIT`: 400, 404, copia, 502/503, y **con permisos de Facebook que faltan,
    `/paginas` vacía y las rutas de Instagram igual** (SC-005).

  **Hecho el 13/10.** `GET /paginas?actualizar=` y `GET /paginas/{paginaId}/publicaciones?actualizar=`
  en `RedesAdminController`, a través de `PaginasDeFacebook`. Los fallos de Meta salen como 502 o 503
  por `ManejadorRedes`, y el 400 y el 404 por el manejador global, sin `codigo`. En
  `contracts/openapi-crm.yaml` se fusionaron las dos rutas y `TipoFacebook`, `PaginaFacebook`,
  `Paginas`, `PublicacionFacebook` y `PublicacionesPagina`, más `permisos` y `faltanFacebook` en
  `EstadoRedes` (T027). Hay 6 pruebas nuevas en `RedesAdminIT`, entre ellas SC-005: el falso de
  Facebook falla si se le pregunta, y aun así `/paginas` responde 200 vacía y Instagram sigue igual.
  **Pruebas al cerrar el backend de la fase 4** (solo los informes de esta ejecución): surefire 103
  suites, 762 pruebas (+27); failsafe 65 suites, 413 (+7; 38 saltadas). Ninguna falla.
- [X] T032 [P] [US2] **La API de la consola**: en `UI/core/redes/redes-api.ts`, `permisos` y
  `faltanFacebook` en `EstadoRedes`, `PaginaFacebook`, `Paginas`, `PublicacionFacebook`,
  `PublicacionesPagina`, `paginas()` y `publicacionesPagina()`.
  - **Pruebas**: `UI/core/redes/redes-api.spec.ts`.

  **Hecho el 13/10.** Escritos a mano desde `contracts/redes-fichas-api.yaml` 0.8.1, con
  `TipoFacebook` (`EVENTO` y `OTRO` incluidos); `permisos` y `faltanFacebook` opcionales en
  `EstadoRedes` (un servidor de antes de la 008 no los manda). `publicacionesPagina()` codifica el id en
  la ruta; las dos llamadas añaden `actualizar` solo si se pide. 3 pruebas más.
- [X] T033 [US2] **El selector y el aviso** en `UI/features/redes/redes-page.ts`: un `<select>` con
  `<optgroup>` «Instagram» y «Facebook» (FR-017); recordar `ig:{id}` o `fb:{id}` en
  `crm.redes.cuenta` (un valor de solo dígitos se lee como `ig:`); pedir las páginas aparte, sin que
  su fallo toque Instagram; el aviso con los permisos que faltan por su nombre (FR-020). Hasta la
  historia 4, Resumen con una página enseña un estado vacío que lleva a Contenido.
  - **Pruebas**: `UI/features/redes/redes-page.spec.ts`.

  **Hecho el 13/10.** `elegida` (`{ red, id }`) sustituye a `ig`, que pasa a `computed`;
  `leerEleccion()` lee `ig:`/`fb:` y los dígitos de la 006. Se conserva el arreglo del 12/10:
  `[selected]` en cada `<option>` de los dos `<optgroup>`, también cuando las páginas llegan después.
  `/paginas` se pide a la vez que el estado y las cuentas, y Instagram no la espera salvo para abrir
  una página guardada (si la clave ya no la lee, se abre la cuenta por defecto). Un fallo de
  `/paginas` es un aviso ámbar («Las páginas de Facebook no se pudieron leer…»), una sola vez si es
  el mismo fallo de la clave. El aviso de permisos junta `faltanFacebook` de `/estado` y de
  `/paginas`, pone cada nombre en `<code>` («a, b y c») y dice qué hace el dueño (añadirlos a la app
  «Renaser Command Center», generar una clave nueva del usuario del sistema y ponerla en el
  servidor), sin la clave. Con una página: título con su nombre y su foto, «Página de Facebook» (y
  «sin permiso de estadísticas» sin ANALYZE), la línea del periodo desde `generadoEn`, el aviso de
  copia, y el periodo no pide nada a Meta (solo mueve la marca). Resumen: `app-estado-vacio` con
  «Ver el contenido de la página», que abre Contenido y deja el foco en su pestaña (lo sustituye
  T047). 13 pruebas nuevas y 6 ajustadas a los valores `ig:{id}`.
- [X] T034 [US2] **Contenido de una página** en `UI/features/redes/contenido-pagina.ts`: las 25 por
  espectadores, «—» al final para las que no tienen cifras, la marca del periodo con `generadoEn` y
  los días elegidos, el tipo y el texto como texto (FR-018); conectado en `redes-page.ts`.
  - **Pruebas**: `UI/features/redes/contenido-pagina.spec.ts`.

  **Hecho el 13/10.** `ContenidoPagina`: columnas Espectadores (con `aria-sort`), Vistas, Reacciones,
  Comentarios, Compartidos y Clics; el tipo («Evento», «Otra»…), la fecha de Lima y «Compartida de
  otra página» van bajo el texto, así a 1366 px el texto no se estrecha. Compartidos 0 es 0 (V8).
  Sin ANALYZE: sin columnas de cifras, por fecha, y un aviso con el motivo y qué hace el dueño. El
  periodo: los días elegidos antes de `generadoEn`. Las filas no abren nada hasta T040 (`puedeAbrir`
  apagado: ni botón ni enlace a Facebook); con él, botón con `idFila()`, `aria-current` y `abrir`,
  ya probado. **Arreglo del ancho a 1366 px** (visto por el dueño el 12/10): con la ficha abierta, las
  dos tablas pasan a `compacta` (texto con su formato y fecha, y la cifra del orden: alcance o
  espectadores); lo demás se oculta con CSS sin volver a pintar las filas, y el texto tiene un mínimo
  de 16 rem (15 compacta). Medido con un servidor falso a 1366 × 768: texto de ~400 px y sin
  desplazamiento lateral. Fase 4 en la consola: **96 archivos, 899 pruebas** (+1 y +29), todas en
  verde; `ng build` sin avisos nuevos (los 3 de presupuesto de siempre).

**Checkpoint**: las páginas se ven y se recuerdan; Instagram no cambió.

---

## Phase 5: User Story 3 - Ver la ficha de una publicación de Facebook (Priority: P3)

**Goal**: tocar una publicación de una página abre su ficha, con lo que Meta da, y lo que no da sale
«No disponible en Facebook».

**Independent Test**: con los falsos, abrir la foto, los dos videos y la compartida (quickstart
§3.3). Con la clave real, comparar con la API y con Business Suite (SC-001, SC-007).

- [X] T035 [US3] **El puerto y el falso**: `ficha(paginaId, postId)` en `LectorFacebook.java`, y en
  `LectorFacebookFalso.java` las fichas: foto, video con desglose, video con menos de 100 personas,
  enlace, compartida, reel sin permiso de gestión, la de la página sin ANALYZE y una borrada.
  - **Pruebas**: `LectorFacebookFalsoTest`.

  **Hecho el 13/10.** El puerto queda `ficha(paginaId, postId, conEstadisticas)`, como
  `publicaciones()`: el servicio sabe si la página tiene ANALYZE (no rellena `paginaNombre`). El falso
  da la ficha de **cada** publicación de sus dos páginas, con las cifras de su fila: foto (con
  «anuncios»), álbum de tres imágenes, video con tiempo visto por edad y sexo (`F.25-34`…) y por país
  (`PE`…), video de menos de 100 (`MINIMO_PERSONAS`), enlace, texto, evento, otra, compartida (todo
  `COMPARTIDA`), reel (reproducción con `PERMISO` y `REEL_SIN_PERMISO_DE_GESTION`), `_12` con
  `FALLO_META`, la página dos (`PERMISO` y `SIN_PERMISO_ESTADISTICAS`) y `BORRADA` (= la portada `_11`:
  sale en la lista y da `PublicacionNoExiste`). Guardados y seguidores siempre `RED`; clics en el enlace
  `SIN_CONFIRMAR`. 9 pruebas nuevas en `LectorFacebookFalsoTest`.
- [X] T036 [US3] **La ficha real** en `LectorFacebookMeta.java` (depende de T008), según research R9 y
  lo apuntado en T004 y T005: grupos en paralelo con la clave de la página, base con
  `period=lifetime`, «clics en el enlace» con `SIN_CONFIRMAR` mientras V3 siga abierta, público,
  reacciones por tipo, interacciones con reacciones y comentarios (compartidos ausentes = 0),
  `COMPARTIDA`, `MINIMO_PERSONAS`, `PERMISO`, `RED` para guardados y seguidores, y el 100/33.
  - **Pruebas**: `LectorFacebookMetaTest`: foto, video, compartida, reel, sin ANALYZE, menos de 100,
    un grupo que falla, solo GET, ninguna clave. Ampliar `MetricasRetiradasTest`.

  **Hecho el 13/10.** Clave de la página (`clavePagina()`, solo en la variable local), el objeto con
  `getPublicacion` (100/33 → `PublicacionNoExiste`) y 5 grupos a la vez: base (`period=lifetime`, la
  entrada `lifetime`), público por `is_from_followers` y por `is_from_ads` (`"1"`/`"0"` →
  `seguidores`/`otros` y `anuncios`/`organico`; la parte que no viene no se rellena), video y tiempo
  visto (solo videos). El desglose se lee de `values[0].value` o de `total_value.breakdowns` (la forma
  no quedó apuntada en V4). Reacciones `{}` = ninguna; tiempo visto vacío = `MINIMO_PERSONAS`; país
  «Peru (PE)» → `PE`. Interacciones = reacciones + comentarios del objeto + compartidos (0 si no hay
  `shares`), o `FALLO_META` diciendo cuál falta. La compartida y la página sin ANALYZE no piden grupos.
  Un tipo de clic que el sondeo no vio se apunta en el registro (para cerrar V3). Nunca REEL ni
  `video_insights`; un 190 tumba la ficha. 9 pruebas en `LectorFacebookMetaTest`;
  `MetricasRetiradasTest` recorre la ficha de una foto, un video y la compartida.
- [X] T037 [US3] **El servicio y la ruta**: `fichaFacebook` en `FichasDePublicacion.java` (el `postId`
  empieza por `{paginaId}_`, si no 404; caché `ficha:fb:{postId}`) y
  `GET /api/admin/redes/paginas/{paginaId}/publicaciones/{postId}` en `RedesAdminController.java`.
  Fusionarla en `contracts/openapi-crm.yaml`.
  - **Pruebas**: `FichasDePublicacionTest` y `RedesAdminIT`.

  **Hecho el 13/10.** `fichaFacebook(paginaId, postId, actualizar)`: 400 por formato, 404 si el `postId`
  no empieza por `{paginaId}_` o la página no está en la lista de la caché (`PaginasDeFacebook.pagina`),
  y la ficha por `cache.ficha("ficha:fb:" + postId, …)` con el `paginaNombre` de la lista; pide
  estadísticas salvo si `puedeVerEstadisticas` es `false`. Ruta
  `GET /paginas/{paginaId}/publicaciones/{postId}?actualizar=`; ruta y `FichaFacebook` fusionadas en
  `contracts/openapi-crm.yaml`. 5 pruebas en `FichasDePublicacionTest` y 6 en `RedesAdminIT` (más el 404
  de la ficha en SC-005). **Pruebas al cerrar el backend de la fase 5** (solo los informes de esta
  ejecución): surefire 103 suites, 785 pruebas (+23); failsafe 65 suites, 419 (+6; 38 saltadas).
  Ninguna falla.
- [X] T038 [P] [US3] **La API de la consola**: `FichaFacebook` y `fichaFacebook()` en
  `UI/core/redes/redes-api.ts`.
  - **Pruebas**: `UI/core/redes/redes-api.spec.ts`.

  **Hecho el 13/10.** `FichaFacebook` como el contrato (resumen con `clicsEnlace` y `clicsTotal`,
  `publico`, `interacciones` con `guardados` y `seguidores`, `reproduccion` nula fuera de los videos)
  y `fichaFacebook(paginaId, postId, actualizar)` con GET a
  `/paginas/{paginaId}/publicaciones/{postId}`, ids codificados. 3 pruebas nuevas.
- [X] T039 [US3] **La ficha de Facebook** en `UI/features/redes/ficha-facebook.ts`: resumen (con la
  nota de que interacciones es una suma), público, reacciones por tipo, reproducción y «tiempo visto»
  por edad y sexo y por país solo en videos, «No disponible en Facebook», los avisos y la línea de
  FR-006.
  - **Pruebas**: `UI/features/redes/ficha-facebook.spec.ts`: foto, video, menos de 100, compartida y
    sin permiso. Ninguna cifra nula sale como 0 (SC-002).

  **Hecho el 13/10.** Resumen: Visualizaciones, Espectadores, Interacciones («Suma de reacciones,
  comentarios y compartidos»), Clics (`post_clicks`), Clics en el enlace («No disponible por ahora»
  con `SIN_CONFIRMAR`) y Seguidores ganados (de `interacciones.seguidores`, «No disponible en
  Facebook»). Público: de seguidores frente a otras personas, y orgánicas frente a anuncios, con su
  porcentaje solo si están las dos partes (una que falta es «—») y una barra `aria-hidden` que
  acompaña al texto. Interacciones: Reacciones (la suma de los tipos; `{}` es un 0 de Meta), Me
  gusta… Me enoja por tipo, comentarios, compartidos y «Veces que se guardó». Videos: tiempo medio y
  total en s o min, reproducciones de 3 s, la línea de FR-022 y el tiempo visto por edad y sexo en
  una tabla de texto (edades por filas, Mujeres/Hombres/Sin especificar por columnas) y por país
  (los 10 primeros, con el nombre en español). `filaDeCifra` de la de Instagram acepta el contexto
  de la red. 16 pruebas nuevas.
- [X] T040 [US3] **Conectar la ficha de Facebook**: las filas de `contenido-pagina.ts` abren la ficha
  como en Instagram; `ficha-publicacion.ts` elige la ficha por red; `redes-page.ts` guarda la red de
  la ficha abierta.
  - **Pruebas**: `contenido-pagina.spec.ts`, `ficha-publicacion.spec.ts` y `redes-page.spec.ts`.

  **Hecho el 13/10.** `puedeAbrir` quitado: cada fila es un botón con `idFila()` y `aria-current`,
  también sin ANALYZE (la ficha enseña la vista previa y el motivo). `FichaPublicacion` pasa de
  `igId` a `red` + `cuentaId` (y `paginaNombre`): pide la ruta de su red y pinta la ficha que llega;
  título «Foto de Página de prueba uno». `redes-page.ts` guarda `FichaAbierta { red, cuentaId,
  publicacion }`; el mismo `<aside>` no modal, el foco al título, Escape o «Cerrar» lo devuelven a
  la fila, y la lista en `compacta`. Cambiar de cuenta o de pestaña la cierra. Consola: **97
  archivos, 926 pruebas** (+1 y +27), todas en verde; `ng build` sin avisos nuevos.

**Checkpoint**: la ficha que pidió el dueño, con Facebook.

---

## Phase 6: User Story 4 - Ver el resumen de una página de Facebook (Priority: P4)

**Goal**: con una página elegida, Resumen enseña sus estadísticas en el periodo, con variación, sin
sumar personas distintas y sin pedir métricas retiradas (tercera ronda del dueño).

**Independent Test**: con los falsos, «Página de prueba uno» con 7 y con 30 días, y «Página de
prueba dos» sin ANALYZE (quickstart §3.4). Con la clave real, SC-009.

- [X] T041 [US4] **El puerto, los tipos y el falso**: las operaciones del resumen en
  `LectorFacebook.java` (research R2), `J/redes/aplicacion/ResumenPagina.java` (data-model), y en
  `LectorFacebookFalso.java` series de 60 días para la página uno (con cifras distintas por periodo
  y un periodo anterior), la página dos sin ANALYZE y un país por debajo de 100.
  - **Pruebas**: `LectorFacebookFalsoTest`.

  **Hecho el 13/10.** Las cinco operaciones de R2 quedan en **una**, `datosPagina(paginaId, rango,
  conEspectadores, conEstadisticas)`, para pedir la clave de la página una sola vez por resumen. Devuelve
  `DatosPagina` en bruto (el lector no suma ni separa periodos): `seguidores` (`followers_count`), ocho
  `Serie<Long>` diarias de `desdeAnterior` a `hasta` con cada `Dia` por su `end_time`, `espectadoresSemana`
  (solo si se pide), las reacciones por día (`{}` = ninguna), el `Publico` del periodo y los
  `seguidoresPorPais`. Una `Serie` lleva sus días **o** un motivo, como `Desglose`. Sin ANALYZE,
  `DatosPagina.soloSeguidores(...)`. `ResumenPagina` como el contrato: `Pagina`, el `Periodo` de la 006,
  `Indicadores` de `ParIndicador(actual, anterior)`, `PuntoDia`, `PuntoSeguidores`, reacciones, público,
  países, avisos y `comoCopia`. El falso: la página uno con un valor por «días atrás» (así 7, 14 y 30 días
  coinciden en los días que comparten), visualizaciones que suben y visitas que bajan, uno de cada cinco días
  sin reacciones, espectadores de la semana menores que la suma de visualizaciones, 1 860 seguidores y 11
  países (varios por debajo de 100); `Fallo.PAISES_VACIOS` da los países vacíos con `SIN_DATO` (V14). La
  dos: solo 58 seguidores; con estadísticas, Meta la niega (#10). 4 pruebas en `LectorFacebookFalsoTest`.
- [X] T042 [US4] **El resumen real** en `LectorFacebookMeta.java` (depende de T008), según research
  R12 y lo apuntado en T006 y T007: con la clave de la página, una llamada de 60 días por grupo con
  `period=day`, los espectadores de la semana, los desgloses de público, los países (`SIN_DATO` si
  vienen vacíos) y `followers_count`; un grupo que falla deja sus indicadores en `FALLO_META`.
  - **Pruebas**: `LectorFacebookMetaTest`: grupos, formas de respuesta, solo GET, ninguna clave.
    Ampliar `MetricasRetiradasTest` con las de página (SC-010).

  **Hecho el 13/10.** `datosPagina`: `clavePagina()` una vez (solo en la variable local), `followers_count`
  con esa clave (si falla, nulo) y 7 grupos de `/{pagina}/insights`, 5 a la vez: `DIARIAS`
  (`page_media_view`, `page_post_engagements`, `page_views_total`, `page_total_actions`,
  `page_actions_post_reactions_total`), `VIDEO` y `SEGUIDORES`, con `period=day` de `desdeAnterior` a `hasta`
  (60 días con 30); `ESPECTADORES` (`page_total_media_view_unique`, `period=week`) solo si se pide; el
  público (`is_from_followers`, `is_from_ads`) de `desde` a `hasta`, sumando los días si Meta da un objeto por
  día o con `total_value.breakdowns`; y `page_follows_country` con `period=lifetime` sin rango (el último
  valor; `[]`, sin valores o `{}` → `SIN_DATO`; «Peru (PE)» → `PE`). Un día sin número no cuenta. Un grupo
  que falla, o que responde sin su métrica, deja sus series en `FALLO_META`; si fallan **todos**, sube el
  fallo (para la copia) y un 190 tumba el resumen. **Anuncios ausentes = 0** (decisión del coordinador del
  13/10, apuntada en research): con la parte orgánica y sin la de anuncios, «anuncios» es 0, también en la
  ficha de Facebook (real y falso; dos pruebas ajustadas). 5 pruebas nuevas en `LectorFacebookMetaTest` y 1
  en `MetricasRetiradasTest` (7 y 30 días y sin ANALYZE; solo GET; ni `page_fans*`, ni `page_impressions*`,
  ni `page_posts_impressions*`, ni las demográficas).
- [X] T043 [US4] **El servicio** en `J/redes/aplicacion/ResumenesDePagina.java`: los periodos de la
  006, separar actual y anterior, sumar los días, neto solo con ganados y perdidos, espectadores solo
  con 7 días (`PERIODO` en 14 y 30, FR-029), `SIN_PERMISO_ESTADISTICAS` sin llamar a las
  estadísticas, y la caché `resumen:fb:{paginaId}:{dias}`.
  - **Pruebas**: `T/redes/aplicacion/ResumenesDePaginaTest.java`: que ninguna cifra de personas
    distintas sale de una suma.

  **Hecho el 13/10.** `resumen(paginaId, dias, actualizar)`: 400 por el id o el periodo (los de
  `ResumenesDeCuenta.PERIODOS`), 404 con `PaginasDeFacebook.pagina()` (de la caché), y la caché
  `resumen:fb:{paginaId}:{dias}` con `ResumenPagina::comoCopia` (va a `redes_copia_detalle`; `CacheRedes` no
  cambia). Un día es del periodo si su fin cae en `(desde, hasta]` y del anterior si cae en
  `(desdeAnterior, desde]`; las cifras que son sumas se suman, y un periodo sin ningún día de Meta lleva
  `SIN_DATO` (no 0: la consola no da variación). Espectadores: solo con 7 días, el valor de la semana que acaba
  el último día de cada periodo, tal cual; con 14 y 30, `PERIODO` y ni se piden. Neto solo con ganados y
  perdidos (si no, el motivo del que falta). Series del periodo con la fecha de `end_time` (perdidos o ganados
  que faltan van nulos), reacciones sumadas por tipo (todos `{}`: partes vacías sin motivo) y los 10 primeros
  países. Sin ANALYZE: `conEstadisticas=false` al lector, `PERMISO` en todo, series vacías, el aviso
  `SIN_PERMISO_ESTADISTICAS` y la cabecera con sus seguidores. 7 pruebas.
- [X] T044 [US4] **La ruta** `GET /api/admin/redes/paginas/{paginaId}/resumen?dias=&actualizar=` en
  `RedesAdminController.java`. Fusionarla en `contracts/openapi-crm.yaml`.
  - **Pruebas**: `RedesAdminIT`: 400 (`dias`), 404, caché y `actualizar`, copia, 502/503, sin ANALYZE.

  **Hecho el 13/10.** `GET /paginas/{paginaId}/resumen?dias=30&actualizar=false` en `RedesAdminController`, a
  través de `ResumenesDePagina`; 502/503 por `ManejadorRedes` y 400/404 por el manejador global, sin
  `codigo`. En `contracts/openapi-crm.yaml`: la ruta, `ParIndicador` y `ResumenPagina` (la forma de
  `contracts/redes-fichas-api.yaml`, sin cambiar nombres), y la nota de anuncios = 0 en `FichaFacebook`. 6
  pruebas en `RedesAdminIT`: 7 días (la forma, espectadores, series, 10 países), 30 por defecto y 14
  (`PERIODO`), sin ANALYZE y países vacíos (`SIN_DATO`), 400/404, memoria, copia en
  `resumen:fb:{paginaId}:7` (ninguna en `redes_copia`) y «actualizar» con Meta caída, 502/503 y ninguna
  clave. **Pruebas al cerrar el backend de la fase 6** (solo los informes de esta ejecución): surefire 104
  suites, 802 pruebas (+17); failsafe 65 suites, 425 (+6; 38 saltadas). Ninguna falla.
- [X] T045 [P] [US4] **La API de la consola**: `ResumenPagina` y `resumenPagina(paginaId, dias,
  actualizar)` en `UI/core/redes/redes-api.ts`.
  - **Pruebas**: `UI/core/redes/redes-api.spec.ts`.

  **Hecho el 13/10.** Escritos a mano desde `contracts/redes-fichas-api.yaml` 0.8.1: `ResumenPagina`,
  `ParIndicador` (`actual` y `anterior`), `DiaSeguidores` (ganados y perdidos nulos si Meta no los
  da) y `AvisoResumenPagina`. `resumenPagina(paginaId, dias, actualizar)` hace GET a
  `/paginas/{paginaId}/resumen` con `dias`, el id codificado y `actualizar` solo si se pide. 3
  pruebas nuevas (forma del JSON, `actualizar` y el 502 sin copia).
- [X] T046 [P] [US4] **Los cálculos de la pantalla** en `UI/features/redes/resumen-pagina-datos.ts`,
  funciones puras como `resumen-redes-datos.ts`: las tarjetas con su variación (sin anterior, sin
  variación), la serie de visualizaciones, la de seguidores, el donut de reacciones, las barras de
  público y de países, y los textos de «No disponible».
  - **Pruebas**: `UI/features/redes/resumen-pagina-datos.spec.ts`.

  **Hecho el 13/10.** Las sumas son del servidor; la consola formatea y compara. Diez tarjetas en el
  orden de FR-028 (dos filas de cinco): variación relativa como en Instagram; sin `anterior.valor`,
  ninguna, y el detalle dice «sin el periodo anterior para comparar». **Neto** con signo («+8»,
  «−3») y su variación en seguidores, no en porcentaje («de −5 a −3» sube 2). **Perdidos** con
  `mejorSiBaja`. **Espectadores** con `PERIODO`: «No disponible para este periodo» y por qué (Meta
  solo da día, semana o 28 días y no se suman días). Una cifra sin valor dice su motivo con
  `ambito: 'pagina'`, o «Meta no la dio» si no llegó; nunca 0. Serie de visualizaciones con su pico;
  la de seguidores como columnas a los dos lados del cero (ganados arriba, perdidos abajo, misma
  escala), con la tabla de texto y los días sin dato contados aparte. Reacciones por tipo para el
  donut (`{}` todo el periodo: sin nota, «Sin reacciones»). Público en sus dos partes con el
  porcentaje entero en la etiqueta; una parte que falta no es 0 (sin porcentajes, y se dice).
  Países: los 10 primeros con su nombre en español; vacío, «Meta no da este dato para esta página.
  Meta lo da a partir de 100 seguidores.» Las líneas de FR-033 y sin ANALYZE. 22 pruebas nuevas.
- [X] T047 [US4] **La pestaña** en `UI/features/redes/resumen-pagina.ts`, con `shared/ui/indicador.ts`
  y `shared/graficos/linea.ts`, `donut.ts` y `barras-embudo.ts`, la línea de FR-033 y el aviso sin
  ANALYZE; `redes-page.ts` enseña este resumen o el de Instagram según la red, con el periodo,
  «Actualizar» y el aviso de copia (sustituye el estado vacío de T033).
  - **Pruebas**: `UI/features/redes/resumen-pagina.spec.ts` y `redes-page.spec.ts`.

  **Hecho el 13/10.** `ResumenPaginaVista`: las diez tarjetas; «Visualizaciones por día» (línea) y
  «Seguidores por día» (columnas propias en SVG, con leyenda en texto, `aria-label` y tabla oculta)
  con los seguidores de hoy aparte; debajo, a dos columnas, «Reacciones por tipo» (donut),
  «Seguidores por país» (barras) y «Público» (barras, a lo alto: a un tercio del ancho la barra se
  quedaba en ~50 px a 1366). La línea de FR-033 una vez. Sin ANALYZE: el aviso con lo que hace el
  dueño, los seguidores de hoy y «Ver las publicaciones de la página», sin ninguna cifra.
  `Indicador` gana `mejorSiBaja` (colores cruzados; la flecha y «Sube»/«Baja» no cambian).
  `redes-page.ts`: con una página, cada pestaña pide lo suyo la primera vez que se abre (Resumen el
  resumen, Contenido las publicaciones); el periodo en Resumen pide el de la página y en Contenido
  sigue sin pedir nada; «Actualizar» pide con `actualizar=true` lo de la pestaña abierta; la línea
  del periodo, el aviso de copia y «· 2,360 seguidores» en el subtítulo salen del resumen (sin
  ANALYZE, sin «comparado con»). Quitados el estado vacío y `textoResumenPagina`. Visto con un
  servidor falso a 1366 × 768, claro y oscuro. Consola: **99 archivos, 969 pruebas** (+2 y +43),
  todas en verde; `ng build` sin avisos nuevos (los 3 de presupuesto de siempre).

**Checkpoint**: la sección completa para Instagram y para páginas.

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T048 **Las claves no se filtran** (SC-006) en `T/redes/ClavesNoSeFiltranIT.java`: con un Meta
  simulado y claves inventadas, recorrer todas las rutas de `redes` (también con fallos) y buscar las
  dos claves en los cuerpos, en `redes_copia`, en `redes_copia_detalle` y en la salida capturada.

  **Hecho el 13/10.** Con `renaser.redes.modo=meta`: los dos lectores **reales** y un
  `ClienteGraphMeta` `@Primary` atado a un `MockRestServiceServer` que hace de Graph API (las cuentas,
  la página con `ANALYZE`, sus publicaciones, las fichas y los `insights`; lo de la página solo responde
  con la clave de la página, como en el sondeo V6, y `me/accounts` manda además `access_token` sin
  pedirlo). Las 8 rutas de `/api/admin/redes` (12 peticiones) con Meta bien, todas 200; después cuatro
  fallos (cifras caídas con un 100, conexión cortada, 190 y un 500 de Meta), cada uno **repitiendo en
  su mensaje la clave con la que se le llamó**, con las mismas rutas, cuatro claves de caché sin copia
  previa (para que se guarde la parcial) y tres 400/404. Ninguna de `CLAVE-DE-PRUEBA-123` ni
  `CLAVE-DE-PAGINA-456` en los cuerpos ni las cabeceras, en `redes_copia` ni `redes_copia_detalle`, ni
  en la salida capturada; todo GET; la de la página nunca en una URL y la del servidor solo en
  `debug_token`. Una segunda prueba llama a cada operación de los dos lectores con cada fallo y busca
  las claves en la traza completa de la excepción (con causas) o en lo que devuelven. Comprobado que
  falla (las dos pruebas) si `ClienteGraphMeta.borrar()` deja de borrar la clave de la página. 2
  pruebas.
- [X] T049 [P] **El flujo e2e** `e2e/maestro/redes-ficha.yaml` con los lectores falsos: abrir una
  ficha de Instagram, cambiar de fila, cerrar con Escape, elegir una página, abrir una ficha de
  Facebook y ver su Resumen. El número del archivo se fija al fusionar; anotarlo en
  `e2e/maestro/README.md`.

  **Hecho el 13/10 (escrito, sin correr: lo corre el coordinador con la revisión visual de T052).**
  Entra por `/redes`; en Contenido toca el reel `uno-1` («Reel de @cuenta.prueba.uno»), cambia a
  `uno-2` («Carrusel de…», sin cerrarse) y cierra con «Cerrar»; elige «Página de prueba uno», abre el
  video `900000000000001_3` («Video de Página de prueba uno») y lo cierra; y en Resumen comprueba las
  tarjetas, «Página de Facebook · … seguidores», «Visualizaciones por día» y «Seguidores por país».
  Ids y textos sacados de los componentes y de los falsos. **Escape no**: `pressKey` de Maestro web
  solo admite Enter y Backspace (lo prueban `redes-page.spec.ts` y `ficha-publicacion.spec.ts`). **El
  selector**: `maestro-web.js` no deja tocar una `<option>` dentro de un `<optgroup>` (solo las enseña
  si su padre tiene el foco, y el padre es el `<optgroup>`), así que el flujo toca el `<select>`,
  escribe el nombre de la página y pulsa Enter; **es el paso que la primera corrida tiene que
  confirmar**. Sin número hasta fusionar; añadido a `config.yaml` (`flows` y `flowsOrder`) y al
  README, con las limitaciones nuevas.
  **Corrido el 13/10** (coordinador): pasa entero con los lectores falsos, a 1024 × 625. Ajustes en el
  flujo: subir hasta el selector tras cerrar la ficha; las pestañas, por su texto dentro de «Secciones
  de Redes sociales» y centradas antes de tocarlas (tras cerrar la ficha quedaban bajo la barra superior
  fija); y en el Resumen, desplazarse hasta la cabecera y hasta «Interacciones». Elegir la página
  escribiendo en el `<select>` funciona.
- [X] T050 [P] **La documentación del módulo**: el javadoc de `J/redes/package-info.java` (lee también
  páginas de Facebook; solo GET por `ClienteGraphMeta`), y comprobar que
  [quickstart.md](quickstart.md) sigue valiendo tal cual.

  **Hecho el 13/10.** `package-info.java`: Instagram y páginas de Facebook, solo GET por
  `ClienteGraphMeta` (vigilado por `SoloLecturaMetaTest`), las dos claves y dónde no llegan
  (`ClavesNoSeFiltranIT`), los dos puertos y las dos tablas de copias. `redes` no tiene README (la 006
  no lo creó) y no se añadió. **quickstart.md no valía tal cual** y se corrigió: el comando de Maestro
  (el del README, consola en el 4300, con `redes-ficha.yaml`), la fila de `ClavesNoSeFiltranIT`, y que
  los modos «faltan permisos» y «Meta caída» del falso solo se encienden desde las pruebas
  (`simular()`), no en `dev`; a mano sí se ve la borrada (`uno-11`, la portada). Además, por la
  decisión del dueño del 13/10, **un resumen de página con algún grupo en `FALLO_META` ya no pisa una
  copia completa** (como la ficha): `ResumenPagina.tieneFalloMeta()` y `CacheRedes.aMedias()`, con la
  prueba `resumenParcialNoPisaLaCopia` en `ResumenesDePaginaTest`; apuntado en `research.md` (R8) y
  `data-model.md`.
- [X] T051 **Todas las pruebas**: respaldar la base local, `./mvnw clean verify`, `npx ng test
  --watch=false` y Maestro; contar solo los informes de esta ejecución y compararlos con T009.

  **Hecho el 13/10.** Sin respaldo: el verify usa `DATABASE_URL='jdbc:postgresql://localhost:1/nada'`, así
  que las pruebas con `@PostgresDisponible` se saltan y no tocan la base de desarrollo. Solo los informes
  de esta ejecución (más nuevos que un archivo marca): **surefire 104 suites, 803 pruebas** (+1 desde
  T044: `resumenParcialNoPisaLaCopia`; +128 desde T009); **failsafe 66 suites, 427 pruebas, 38 saltadas**
  (+2: `ClavesNoSeFiltranIT`; +38 desde T009). Ninguna falla ni error. Consola: **99 archivos, 969
  pruebas**, todas en verde (como T047; los dos inestables conocidos pasaron esta vez); `ng build` sin
  avisos nuevos (los 3 de presupuesto de siempre). **Maestro no se corrió aquí**: `redes-ficha.yaml`
  (T049) y la suite los corre el coordinador con T052.
- [X] T052 **Revisión visual final en tema claro y oscuro** (SC-008 y SC-012): con los falsos, a
  1366 × 768 y a 1920 × 1080, con el acento cambiado en Ajustes, con ratón y con teclado, revisar el
  panel, las dos fichas, la vista previa y el carrusel, el selector agrupado, Contenido de una página
  y el Resumen de una página: letra base de 16 px y nada por debajo de 14, contraste 7:1 del texto
  secundario, controles de 40 px (44 px con el dedo), foco visible, ninguna gráfica vacía y ninguna
  cifra 0 que Meta no dio. Capturas de cada pantalla en los dos temas para el dueño; si se añadió un
  par de tokens, registrarlo en `UI/shared/ui/contraste.spec.ts`.

  **Cambio pedido en la revisión (13/10, quinta ronda; FR-035).** Contenido de Instagram y de las
  páginas abre por fecha, la más nueva arriba («Publicaciones más recientes»), con los botones
  «Más recientes» / «Más alcance» o «Más espectadores» (`.chip` con `aria-pressed`, recordados por
  red en `crm.redes.orden.instagram` y `crm.redes.orden.facebook`). Una página sin «Estadísticas» va
  por fecha y sin botones. La lista compacta queda con el texto, su tipo y su fecha, y el alcance o
  los espectadores. Hecho en `contenido-redes.ts` y `contenido-pagina.ts`, con sus pruebas y las de
  `redes-page.spec.ts`; `e2e/maestro/redes-ficha.yaml` usa los títulos nuevos y prueba los dos
  botones. **Falta**: revisarlo en la pasada visual de esta tarea (y volver a correr el flujo).

**Checkpoint**: lista para revisión del dueño y para el PR (que hace Andy).

---

## Phase 8: Fusión y despliegue (Andy y el dueño)


  **Hecho el 13/10** (dueño y coordinador). El dueño lo revisó en su navegador con sus cuentas reales
  (Instagram y las 5 páginas de Facebook): Contenido, ficha y Resumen.
  - Pidió que Contenido saliera de la más nueva a la más antigua (FR-035, ya hecho).
  - El coordinador comprobó con la clave real la ficha de Instagram (reel, carrusel y foto), las
    páginas, el Contenido de Renaser Consulting, la ficha de un video y el Resumen de 7 días.
  - Se corrigió el «Público»: Meta lo da como una entrada por parte (`{"value":1,"is_from_followers":"1"}`),
    no como un objeto. Ahora se lee bien en la ficha y en el Resumen, con prueba nueva.
- [X] T053 **Renumerar la migración** antes del PR: `MIG/V28__redes_copia_detalle.sql` pasa al primer
  número libre de `main` en ese momento (hoy V23 en `main`; V24–V25 de la 005, V27 de la 007,
  V20–V26 de `new-chatbot`). Actualizar el número en `data-model.md`, `research.md` y el comentario
  de la migración, y volver a correr `MigracionRedesDetalleIT`.

  **Hecho el 13/10** (coordinador). Pasa a `V26__redes_copia_detalle.sql`, con la 005 (V24 y V25)
  fusionada antes. Están al día el comentario de la migración, `MigracionRedesDetalleIT`, `CacheRedes`,
  `CacheRedesTest` y los documentos de la spec.
  - Aviso para quien fusione `new-chatbot`: su V20–V26 choca con la numeración de `main` (V20–V26).
- [ ] T054 **Respaldo de la base de producción** con `deploy/respaldo.sh` antes de desplegar
  (constitución VI). No se despliega el día de un evento.
- [ ] T055 **La clave nueva en producción** (el dueño): en `RENASER_REDES_META_TOKEN`, sin escribirla
  en ningún sitio; reiniciar y comprobar en la consola que no faltan permisos de Facebook, que salen
  las páginas y que el indicador de conversaciones de la 006 sigue (V16).
- [ ] T056 **Validación con la clave real** (quickstart §4) con el dueño: SC-001, SC-002, SC-003,
  SC-007 (Klein Merma, si T002 la encontró), SC-009 y SC-011. Lo que no coincida se apunta y se
  decide con él.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Sondeo (fase 1)**: no depende de nada en el código, pero **necesita la clave nueva**. Bloquea
  T018, T029, T036 y T042 (la interpretación de respuestas reales).
- **Foundational (fase 2)**: puede empezar sin el sondeo. Bloquea todas las historias.
- **US1 (fase 3)**: tras la fase 2; T018 además tras T008.
- **US2 (fase 4)**: tras la fase 2; T029 tras T008. Independiente de US1 en el backend; en la consola
  comparte `redes-page.ts`, así que va después de T026.
- **US3 (fase 5)**: tras US2 (necesita las páginas) y T008. Reutiliza el panel de US1.
- **US4 (fase 6)**: tras US2 (las páginas) y, por decisión del dueño, después de US3.
- **Polish (fase 7)**: tras las historias que se quieran entregar. T052 es la última de código.
- **Despliegue (fase 8)**: tras la fase 7.

### Within Each User Story

- El puerto y el falso antes que el lector real; el lector antes que el servicio; el servicio antes
  que la ruta; la API de la consola antes que los componentes.
- Cada tarea lleva sus pruebas y no se cierra con pruebas en rojo.

### Parallel Opportunities

- Fase 2: T011, T012, T013, T015 y T016 a la vez, tras T010 (T011) o sin él.
- US1: T021 y T022 a la vez, y mientras tanto el backend (T017–T020).
- US2: T032 mientras se hace el backend (T027–T031).
- US3: T038 mientras T035–T037.
- US4: T045 y T046 mientras T041–T044.
- Polish: T049 y T050 a la vez.

### Parallel Example: User Story 1

```bash
# Backend y consola a la vez, en archivos distintos:
Task: "T017 [US1] El puerto y el falso de la ficha de Instagram"
Task: "T021 [P] [US1] La API de la consola (redes-api.ts)"
Task: "T022 [P] [US1] La vista previa (vista-previa-publicacion.ts)"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Fase 1 (sondeo) en cuanto exista la clave; fase 2 mientras tanto.
2. Fase 3: la ficha de Instagram.
3. **Parar y validar**: quickstart §3.1 con los falsos, y SC-001/SC-002 con la clave real.
4. Se puede desplegar sola (con T053–T055): no necesita los permisos de Facebook.

### Incremental Delivery

1. Sondeo + Foundational → base lista.
2. US1 → la ficha de Instagram (MVP).
3. US2 → las páginas en el selector y su Contenido.
4. US3 → la ficha de Facebook (la que pidió el dueño).
5. US4 → el Resumen de las páginas.
6. Polish, revisión visual final y despliegue.

---

## Notes

- [P] = otro archivo y sin dependencias pendientes.
- [Story] = la historia de la spec, para poder seguirla.
- Las preguntas abiertas del dueño están en [plan.md](plan.md#preguntas-abiertas-para-el-dueño);
  cada tarea sigue la opción por defecto hasta que el dueño diga otra cosa.
