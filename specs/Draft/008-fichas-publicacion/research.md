# Research: Ficha de cada publicación en Redes sociales

**Fase 0 de** [plan.md](plan.md) · **Fecha**: 2026-10-12

Cada decisión sale de leer dos cosas:

- **El CRM**: la rama `008-fichas-publicacion`, que es `main` en `90bfa00` (la 006 y la 003 ya
  fusionadas, migraciones hasta V23) más la spec.
- **La documentación de Meta** que cita el anexo de la [spec](spec.md), consultada el 12/10/2026.

No queda ningún «NEEDS CLARIFICATION» abierto en el diseño. Lo que **solo una llamada real puede
decir** está en [R0](#r0-lo-que-se-confirma-con-la-clave-real) y es la primera fase de
[tasks.md](tasks.md). Hasta entonces, el diseño no da por buena ninguna respuesta de Meta que no se
haya visto.

**Sondeo cerrado el 12/10 (T008).** Las llamadas reales están en
[«Resultados de las llamadas reales»](#resultados-de-las-llamadas-reales), y R1, R3, R5, R6, R9 y R12
ya siguen lo que se vio. Solo queda abierto **V3** (el nombre del tipo de «clics en el enlace»): hasta
verlo en una publicación con enlace, esa cifra sale «No disponible» (decisión del dueño, 12/10).

Lo que el código de hoy obliga a tener en cuenta:

- **El módulo `redes`** (006) tiene un puerto, `LectorInstagram`, con un real
  (`LectorInstagramMeta`) y un falso (`LectorInstagramFalso`), una caché de 10 minutos con la última
  copia buena (`CacheRedes` y la tabla `redes_copia`) y tres rutas en `/api/admin/redes`.
- **`LectorInstagramMeta` ya hace solo GET**, con la clave en la cabecera `Authorization: Bearer`,
  reintentos con los códigos 4, 17, 32 y 613, y `borrar()` de la clave y de la de la página. Toda la
  mecánica HTTP es privada de esa clase.
- **`me/accounts` ya se llama** para encontrar las cuentas de Instagram, y descarta las páginas sin
  Instagram. **Las páginas de Facebook salen de esa misma llamada.**
- **`conversaciones()` ya pide la clave de una página** (`/{pagina}?fields=access_token`) y la tiene
  solo en memoria. Es el precedente para leer las publicaciones de una página.
- **`redes_copia` tiene un CHECK** que solo admite `cuentas` y `resumen:%`
  (`V20__redes_sociales.sql`). Una copia de ficha no cabe ahí sin cambiar la restricción.
- **La consola**: `features/redes/redes-page.ts` (cabecera, selector de cuenta, periodo, avisos y
  pestañas) y `features/redes/contenido-redes.ts` (la tabla de las 25, donde hoy cada fila es un
  enlace a Instagram). Pipeline, Calendario y Generador son todavía marcadores.
- **No hay CSP** en `deploy/Caddyfile`, `crm-ui/src/index.html` ni Spring: las imágenes del CDN de
  Meta cargan. El service worker (`ngsw-config.json`) no tiene `dataGroups` ni cachea otros
  orígenes.

**Las migraciones entre ramas**:

| Rama | Migraciones |
|---|---|
| `main` | Hasta V23 |
| La 005 (editor de flyers) | V24 y V25 |
| `new-chatbot` | Sus V20–V26 |
| La 007 | Planea V27 |
| **Esta, la 008** | **V28, provisional** (R4) |

---

## R0. Lo que se confirma con la clave real

**Decision**: antes de escribir el código que interpreta una respuesta de Meta, se hacen las
llamadas reales de [quickstart.md](quickstart.md#1-sondeo-con-la-clave-real), todas GET, y se
apuntan los resultados en la sección [«Resultados de las llamadas reales»](#resultados-de-las-llamadas-reales)
de este archivo. **Nada de esa sección se rellena sin haber hecho la llamada.**

| # | Qué se confirma | De qué depende |
|---|---|---|
| V1 | Los permisos de la clave nueva (`debug_token` → `scopes`), y que lee Paraíso Renaser y Renaser Experience | R5 (permisos), R9 |
| V2 | Si la página **Klein Merma** sale en `me/accounts` con la tarea `ANALYZE` | SC-007; si no sale, el dueño la asigna o se valida con otra página |
| V3 | Qué tipo de `post_clicks_by_type` es «clics en el enlace» (`link clicks` u otro) | La cifra «Clics en el enlace» de Facebook |
| V4 | Si `post_media_view` responde con `breakdown=is_from_followers` y `breakdown=is_from_ads` en publicaciones de la página | La parte «Público» de Facebook |
| V5 | Que `post_impressions` ya no responde en la v26.0 | Que el lector no la pida |
| V6 | Si leer `/{pagina}/posts` pide `pages_read_user_content` | El paso 2 del dueño en Meta y la lista de permisos que se comprueban |
| V7 | Qué dan los reels de Facebook sin `pages_manage_engagement`, y si salen en `/posts` | La ficha de un reel de Facebook |
| V8 | Si `shares` falta cuando una publicación no se compartió nunca, y cómo se marca una compartida de otra página (`parent_id`, `status_type`) | No inventar un 0 (FR-005) y FR-023 |
| V9 | En Instagram, que responden en la v26.0 `reposts`, `reels_skip_rate`, `profile_activity` con `breakdown=action_type`, `total_views`/`total_likes`/`total_comments` y `facebook_views`/`crossposted_views`; y qué devuelve Meta al pedir `follows` o `profile_visits` de un reel | Los grupos de métricas de R6 |
| V10 | Que el objeto de Instagram da `owner`, y que `like_count` falta con los me gusta ocultos | La comprobación de la cuenta (R7) y el aviso de me gusta ocultos |
| V11 | Que `me/accounts` da `tasks` y `picture` con la clave del usuario del sistema | Si una página puede leer estadísticas (R5) |
| V12 | **Resumen de la página**: que responden en la v26.0, con `period=day` y un rango de hasta 60 días, `page_media_view`, `page_post_engagements`, `page_views_total`, `page_video_views`, `page_video_view_time`, `page_total_actions`, `page_daily_follows_unique`, `page_daily_unfollows_unique` y `page_actions_post_reactions_total` (y su forma: un objeto por tipo) | Los indicadores y las series de R12 |
| V13 | **Resumen de la página**: `page_total_media_view_unique` con `period=week` (y `days_28`), y `page_media_view` con `breakdown=is_from_followers` e `is_from_ads` a nivel de página | Espectadores y público de R12 |
| V14 | **Resumen de la página**: que `page_follows_country` existe y su forma, y que la página da `followers_count` | Seguidores por país y seguidores hoy |
| V15 | **Resumen de la página**: que las retiradas (`page_fans`, `page_impressions`, `page_impressions_unique`) devuelven error en la v26.0 | Que el lector no las pida (SC-010) |
| V16 | Si la clave nueva conserva los permisos de las conversaciones de Instagram que usa hoy el Resumen de la 006 (la lista del dueño no los nombra) | Que el indicador de conversaciones de la 006 no se apague sin avisar |

**Rationale**: la spec ya marca V3–V7 y V12–V15 como «a confirmar con una llamada real». V1, V2,
V8–V11 y V16 son del mismo tipo: el diseño se apoya en ellos y la documentación no basta. Hacerlos primero evita
escribir un traductor para una respuesta que no existe.

**Alternatives considered**: **implementar con lo que dice la documentación y corregir después.**
Se descarta: es justo lo que la spec prohíbe (FR-005: ninguna cifra inventada), y las pruebas con
un Meta simulado darían por buena una forma de respuesta que nadie vio.

## R1. La clave nueva tiene más permisos de los que el CRM usa

**Decision**: se deja escrito, y el CRM se protege solo.

- **Lo que tiene la clave nueva** (visto con `debug_token` el 12/10, V1): los de lectura
  (`pages_show_list`, `pages_read_engagement`, `pages_read_user_content`, `read_insights`,
  `instagram_basic`, `instagram_manage_insights`), los de las conversaciones
  (`instagram_manage_messages`, V16), `business_management` y `public_profile`, **y además**
  `instagram_content_publish`, `pages_manage_posts` y `ads_read`. No vence. Lee Paraíso de Renaser;
  **Renaser Experience no sale** en `me/accounts`.
- **La clave de producción de hoy** no tiene `read_insights`, `pages_read_user_content` ni `ads_read`.
  Con ella, `/estado` dirá que faltan los dos primeros y las páginas no se verán. Por eso sigue en
  pie T055: el dueño pone la clave nueva en producción.
- **Lo que usa esta spec**: solo los de lectura. **El CRM nunca usa los de publicar** (FR-024).
  `ads_read` tampoco se usa: las cifras con promoción de Instagram salen de las métricas de la
  publicación, no de la API de anuncios.
- **Las claves de página** que el CRM pide a Meta heredan los permisos de la clave del usuario del
  sistema. También podrían publicar. Por eso la protección no depende de qué clave se use.
- **Lo que puede faltar**: la lista del dueño no nombra los permisos de las conversaciones de
  Instagram que el Resumen de la 006 usa hoy para contar las conversaciones. Si la clave nueva no los
  tiene, ese indicador pasa a «no disponible» con el motivo de Meta (la 006 ya lo maneja así), pero
  el equipo lo notaría como una pérdida. V16 lo comprueba antes de cambiar la clave en producción.
- **Contradicción con la spec**: el paso 3 de «Qué tiene que hacer el dueño en Meta» dice «Ningún
  permiso que publique, responda o cambie algo», y la Clarification del 12/10 dice que «la clave se
  queda de solo lectura». La clave que el dueño va a generar no cumple eso. **Lo decide el dueño**
  (ver «Preguntas abiertas» en [plan.md](plan.md#preguntas-abiertas-para-el-dueño)).

**Cómo se protege el CRM, por construcción y con pruebas**:

1. **Un solo sitio habla con Meta**: `ClienteGraphMeta` (R3). Es la única clase de `redes` que usa
   `RestClient`, y solo llama a `RestClient.get()`.
2. **Una regla de arquitectura**, `SoloLecturaMetaTest`, con ArchUnit (que ya llega en el classpath
   de pruebas por `spring-modulith-core`, versión 1.4.2; no es una dependencia nueva):
   - ninguna clase de `..redes..` salvo `ClienteGraphMeta` usa `RestClient`, `RestTemplate`,
     `WebClient` ni `java.net.http.HttpClient`;
   - `ClienteGraphMeta` no llama a `RestClient.post/put/patch/delete/method`.
3. **Cada prueba del lector con un Meta simulado** comprueba `method(HttpMethod.GET)` en cada
   petición esperada, como ya hace `LectorInstagramMetaTest`.
4. **El puerto no tiene operaciones de escritura**: ni `LectorInstagram` ni `LectorFacebook`
   declaran nada que publique, comente o reaccione.

**Rationale**: una regla escrita en una prueba no depende de que alguien se acuerde. Si un cambio
futuro mete un POST en `redes`, `./mvnw verify` falla.

**Alternatives considered**:
- **Confiar en la revisión de código.** Se descarta: no deja rastro y se olvida.
- **Un `ClientHttpRequestInterceptor` que rechace todo lo que no sea GET.** Se puede añadir además,
  pero no sustituye a la prueba: un interceptor se quita con un cambio de configuración. Se deja
  como mejora opcional, fuera de las tareas.

## R2. Dos puertos: `LectorInstagram` crece y `LectorFacebook` es nuevo

**Decision**:

- **`LectorInstagram`** gana una operación, `ficha(igId, mediaId)`, y `EstadoClave` gana la lista de
  permisos (R5).
- **`LectorFacebook`**, nuevo, en `redes/aplicacion/`, con `paginas()`, `publicaciones(paginaId)`,
  `ficha(paginaId, postId)` y, para el Resumen de la página (R12), `perfilPagina(paginaId)`,
  `seriesPagina(paginaId, desde, hasta)`, `unicosPagina(paginaId, periodo, hasta)`,
  `publicoPagina(paginaId, desde, hasta)` y `seguidoresPorPais(paginaId)`.
- **Cada uno tiene su real y su falso**: `LectorFacebookMeta` y `LectorFacebookFalso`, elegidos por
  `renaser.redes.modo` en `RedesConfig`, igual que los de Instagram. `application-dev.yaml` ya fija
  `fake` (constitución VI).
- **El falso de Facebook** tiene dos páginas **ficticias** («Página de prueba uno», con estadísticas,
  y «Página de prueba dos», sin la tarea `ANALYZE`), con una foto, un video con desglose, un video
  con menos de 100 personas, un enlace, un texto, una compartida de otra página y un reel. Permite
  simular que faltan los permisos de Facebook.
- **El falso de Instagram** gana fichas para sus publicaciones: un post, un carrusel con tres
  imágenes, un reel, uno con me gusta ocultos y la antigua sin métricas que ya tiene.

**Rationale**: Instagram y Facebook son dos redes con métricas, tipos y permisos distintos. Un
puerto por red mantiene cada traducción pequeña y se prueba por separado. Las páginas salen de la
misma llamada `me/accounts`, pero cada lector la hace por su lado: así un fallo de Facebook no
toca Instagram (FR-020).

**Alternatives considered**:
- **Un solo puerto `LectorMeta` para las dos redes.** Se descarta: mezcla dos traducciones grandes en
  una clase, y una prueba de Instagram tendría que simular Facebook.
- **Leer las páginas dentro de `cuentas()` de Instagram y guardarlas en la copia `cuentas`.** Se
  descarta: un fallo de permisos de Facebook rompería la lista de Instagram, y la copia mezclaría
  las dos redes.

## R3. `ClienteGraphMeta`: la mecánica HTTP, en un solo sitio y solo GET

**Decision**: se saca de `LectorInstagramMeta` a una clase de `redes/infraestructura/`,
`ClienteGraphMeta`, lo que hoy es privado:

- `get(ruta, parametros)` y `get(ruta, parametros, clavePagina)`: la URL con
  `UriComponentsBuilder`, la clave en `Authorization: Bearer`, la lectura del JSON y los errores de
  Meta;
- los reintentos: dos, con 2 s y 4 s, con los códigos 4, 17, 32 y 613 **y además 80001**, el límite
  de uso por página que Meta usa en las llamadas a páginas de Facebook;
- el 190 → `FalloMeta.ClaveInvalida`, **salvo con el subcódigo 2069032** («must be called with a Page
  Access Token», V6 y V12): ese 190 no dice que la clave venció, sino que la llamada pedía la clave
  de la página. Es `FalloMeta.NoDisponible` con el mensaje de Meta, para que la consola no pida una
  clave nueva sin motivo;
- el código y el subcódigo de Meta viajan en `FalloMeta.NoDisponible` (`codigoMeta`,
  `subcodigoMeta`), para que cada lector distinga los errores que tienen su propio motivo (el
  «Fatal» 2207086 de Instagram, R6);
- el código 100 con subcódigo 33 («el objeto no existe o no se puede cargar») →
  `PublicacionNoExiste` (R7), solo en las llamadas que lo piden;
- `borrar(texto, clavePagina)`;
- `clavePagina(paginaId)`: pide la clave de la página y la devuelve **solo en memoria**.

`LectorInstagramMeta` y `LectorFacebookMeta` la usan los dos. **La refactorización no cambia el
comportamiento**: `LectorInstagramMetaTest` tiene que seguir pasando sin tocarlo, salvo los
imports si hiciera falta.

**Las claves de página**:

- **hacen falta** (sondeo, V6 y V12): `/{pagina}/posts`, `/{pagina}/published_posts`, las
  estadísticas de cada publicación y las de la página **solo responden con la clave de la página**.
  Con la del usuario del sistema dan 190 (subcódigo 2069032) o 210 («A page access token is
  required»). `me/accounts` sí va con la del usuario del sistema;
- se piden **en cada lectura de una página** (una llamada más: `GET /{pagina}?fields=access_token`,
  como ya hace `conversaciones()`), no se guardan en un mapa ni en la copia;
- **nunca** se piden con `me/accounts?fields=access_token`: esa respuesta iría a la copia
  `paginas` de la base. La lista de páginas se pide sin ese campo;
- `borrar()` las quita de todo mensaje de error.

**Rationale**: con un solo sitio que hace HTTP, la regla de solo lectura (R1) y la de no filtrar la
clave (FR-025) se comprueban en una clase. Pedir la clave de la página cada vez cuesta una llamada,
pero no deja ninguna clave viva más allá de la petición.

**Alternatives considered**:
- **Copiar la mecánica en `LectorFacebookMeta`.** Se descarta: dos copias de los reintentos y de
  `borrar()` acaban divergiendo.
- **Guardar las claves de página 10 minutos en memoria.** Se descarta por ahora: ahorra una llamada
  por lectura y añade un sitio más donde vive una clave. Se puede retomar si el sondeo muestra
  límites de uso.

## R4. La copia de las fichas: una tabla nueva, `redes_copia_detalle` (V28)

**Decision**: **hace falta una migración**, solo aditiva: una tabla nueva, `redes_copia_detalle`,
con la misma forma que `redes_copia`, para las claves nuevas:

| Clave | Qué guarda |
|---|---|
| `paginas` | La lista de páginas de Facebook |
| `publicaciones:fb:{paginaId}` | Las 25 publicaciones de una página, con sus cifras de la lista |
| `ficha:ig:{mediaId}` | La última ficha buena de una publicación de Instagram |
| `ficha:fb:{postId}` | La última ficha buena de una publicación de Facebook |
| `resumen:fb:{paginaId}:{dias}` | El último resumen bueno de una página en un periodo (R12) |

El resumen de la página **no se guarda como foto diaria**: se lee de Meta en vivo, como el de
Instagram en la 006, porque Meta guarda las series diarias de la página y las devuelve por rango.
Solo se guarda la última respuesta buena.

- **Las cifras se leen de Meta en vivo**, con la caché de 10 minutos en memoria (FR-007). La tabla
  solo guarda **la última respuesta buena**, para enseñarla si Meta falla, como en la 006.
- **El número**: `V26__redes_copia_detalle.sql`. **Es provisional y hay que renumerarlo al
  fusionar**, al primer número libre de `main` en ese momento. Hoy `main` llega a V23, la 005 usa
  V24 y V25, `new-chatbot` tiene sus V20–V26 y la 007 planea V27. Hay una tarea explícita para
  renumerarla antes del PR.
- **Se aplica después de un respaldo** (constitución VI), y se añade a `PruebaDeIntegracion.TABLAS`.

**Por qué no se evita la migración**, como se prefería:

- **FR-007 pide guardar la última ficha buena** de cada publicación, para enseñarla con su fecha si
  Meta falla. En memoria se pierde con cada reinicio y cada despliegue, que es justo cuando más
  falta hace.
- **`redes_copia` no la admite**: su CHECK (`clave = 'cuentas' OR clave LIKE 'resumen:%'`) rechaza
  las claves nuevas. Cambiar ese CHECK es quitar una restricción y poner otra: no es aditivo, y
  `V20` ya está aplicada en producción y no se edita.
- **Disfrazar las claves** (`resumen:ficha:…`) pasaría el CHECK, pero rompe su sentido y confundiría
  a quien lea la tabla.

**Cuánto crece**: una fila por publicación cuya ficha se abrió alguna vez, más una por página. Con
tres cuentas y unas páginas, son cientos de filas al año. No hace falta limpiarla en esta spec.

**Rationale**: una tabla nueva es la forma aditiva más simple de cumplir FR-007, y repite un patrón
que ya funciona.

**Decidido por el dueño el 12/10**: sí a la migración (pregunta 3 del plan).

**Alternatives considered**:
- **Copia solo en memoria, sin migración.** Cumple la caché, pero no FR-007 tras un reinicio. El
  dueño la descartó el 12/10.
- **Ampliar el CHECK de `redes_copia`.** Se descarta: no es aditivo.

## R5. Los permisos de la clave y las páginas

**Decision**:

- **`estadoClave()`** ya llama a `debug_token`. Ahora además lee `data.scopes` y lo devuelve en
  `EstadoClave.permisos`. Ninguna clave viaja en la respuesta: solo los nombres de los permisos.
- **`GET /api/admin/redes/estado`** gana dos campos, opcionales y aditivos:
  - `permisos`: los que tiene la clave;
  - `faltanFacebook`: los de Facebook que faltan, por su nombre (FR-020).
- **Los permisos de Facebook que se comprueban** (cerrado en T008): `pages_show_list`,
  `pages_read_engagement`, `read_insights` y `pages_read_user_content`. El último se queda en la
  lista: la documentación de Meta lo pide para leer `/{pagina}/posts`, la clave nueva lo tiene, y el
  sondeo no pudo probar la arista sin él (V6). La lista vive en una constante de `aplicacion`
  (`PermisosFacebook`), con su prueba. Con la clave de producción de hoy faltarían `read_insights` y
  `pages_read_user_content` (V1).
- **Las páginas** salen de `me/accounts?fields=id,name,picture{url},tasks&limit=100`, con la clave
  del usuario del sistema. Meta da `tasks` y `picture` en las cinco páginas (V11). Una página sin
  `ANALYZE` en `tasks` sale en el selector con `puedeVerEstadisticas: false` (caso borde de la
  spec). `puedeVerEstadisticas` sigue pudiendo ser nulo por si un día Meta no da `tasks`; entonces se
  intenta leer.
- **Si faltan permisos de Facebook**, `GET /paginas` responde 200 con la lista vacía y
  `faltanFacebook` relleno. Instagram no se entera (FR-020 y SC-005).
- **Los permisos de más** (`instagram_content_publish`, `pages_manage_posts`, `ads_read`) van en
  `permisos`, pero la consola no avisa de ellos salvo que el dueño lo pida (pregunta abierta).

**Rationale**: `debug_token` ya se llama y ya se cachea 10 minutos. Leer `scopes` no añade ninguna
llamada. Responder 200 con la lista vacía deja que la consola enseñe el aviso sin tratarlo como un
error.

**Alternatives considered**: **probar a leer una página y deducir el permiso del error.** Se
descarta: Meta da el mismo código para varios motivos (R7), y no diría el nombre del permiso.

## R6. Las cifras de Instagram por publicación

**Decision**: la ficha se arma con **una llamada al objeto** y **varios grupos de métricas en
paralelo**, cada grupo en su propia llamada, porque Meta rechaza la petición entera si una sola
métrica no vale para ese tipo:

| Grupo | Métricas | Tipos | Visto en el sondeo (V9, V10) |
|---|---|---|---|
| Objeto | `id,caption,media_type,media_product_type,media_url,thumbnail_url,permalink,timestamp,like_count,comments_count,owner,children{id,media_type,media_url,thumbnail_url}` | Todos | `owner`, `like_count` y `comments_count` llegan en imagen, carrusel y reel |
| Base | `views,reach,total_interactions,likes,comments,shares,saved` | Todos | Las de la 006 |
| Reposts | `reposts` | Todos | Responde en imagen, carrusel y reel |
| Perfil | `follows,profile_visits` | Post, carrusel y video de feed. **Nunca en reels** | En reel: error 100 «does not support … for this media product type» |
| Acciones en el perfil | `profile_activity` con `breakdown=action_type` | Post, carrusel y video de feed. **Nunca en reels** | Igual que el perfil |
| Reproducción | `ig_reels_avg_watch_time,ig_reels_video_view_total_time` | Reels | Responde |
| Saltado en 3 s | `reels_skip_rate` | Reels | Un porcentaje, p. ej. `83.3` |
| En Facebook | `facebook_views` | Fotos, carruseles y reels (la cifra `vistasEnFacebook` del resumen; dueño, 12/10) | Responde si la publicación se publicó también en Facebook; si no, el «Fatal» 2207086 |
| Con promoción | `total_views,total_likes,total_comments` | Todos | Responde en imagen, carrusel y reel |

- **Como mucho 5 llamadas a la vez**, en hilos virtuales con un semáforo, como `publicaciones()`.
  Unas 7 llamadas por ficha, en menos de 10 s sin caché (SC-003).
- **Lo que no vale para el tipo** no se pide: sale con el motivo `TIPO` («No disponible para este
  tipo»). En un reel, los seguidores, las visitas al perfil y las acciones en el perfil: Meta da el
  error 100 si se piden (V9), así que **no se piden**.
- **El «Fatal» de las vistas en Facebook**: si `facebook_views` responde HTTP 400 con código -1 y
  subcódigo 2207086 (mensaje «Fatal»), la cifra sale con el motivo `SIN_DATO` («Meta no da este dato
  para esta publicación») y el detalle «Meta solo lo da si la publicación se publicó también en
  Facebook». **No es `FALLO_META`**: es la respuesta normal de Meta para lo que no se cruzó (V9).
  Cualquier otro error del grupo sí es `FALLO_META`.
- **`crossposted_views` no se pide**: la ficha no tiene una cifra para él (`vistasEnFacebook` es
  `facebook_views`), da el error 100 en imagen y carrusel y el mismo «Fatal» en reels (V9).
- **`facebook_views` en posts y carruseles**: el sondeo vio que también responde en una imagen
  publicada también en Facebook. El dueño decidió el 12/10 enseñarla en fotos, carruseles y reels:
  va en el resumen de la ficha (`vistasEnFacebook`), no en `reproduccion`.
- **Un grupo que falla** no tumba la ficha: sus cifras salen con el motivo `FALLO_META` y el mensaje
  de Meta sin la clave. El resto se ve (caso borde de la spec).
- **Una publicación de más de dos años**, o anterior a la cuenta profesional: si el grupo base falla
  con el error de Meta de publicación sin estadísticas, todas las cifras de estadísticas salen con
  el motivo `ANTIGUEDAD`, y la ficha enseña la vista previa, `like_count` y `comments_count`.
- **Los me gusta ocultos**: si el objeto no trae `like_count` pero las estadísticas sí dan `likes`,
  la ficha lleva el aviso `ME_GUSTA_OCULTOS`. **No se vio** en el sondeo (ninguna de las 6
  publicaciones tenía los me gusta ocultos, V10): la regla sigue la documentación y se prueba con el
  falso.
- **Un video de feed** (`media_type=VIDEO` y `media_product_type=FEED`) no salió en el sondeo. Se le
  piden los grupos de un post; si el perfil o las acciones fallan, salen con `FALLO_META` y el
  mensaje de Meta.
- **Con promoción (FR-015)**: si `total_views` (o `total_likes`, `total_comments`) llega y es
  distinto del orgánico, la cifra lleva los dos valores y se dice cuál incluye la promoción.
- **Las unidades**: los tiempos de Meta llegan en milisegundos y se devuelven en milisegundos. La
  consola los pinta en segundos o minutos (FR-010). `reels_skip_rate` llega ya como porcentaje
  (`83.3` es el 83,3 %) y se devuelve tal cual, con su decimal.
- **Las retiradas no se piden**: `impressions`, `plays`, `video_views`, `clips_replays_count` ni
  `ig_reels_aggregated_all_plays_count`.

**Rationale**: separar en grupos es lo que permite que «No disponible» sea por cifra y no por
ficha, y que una métrica nueva que todavía no responda no apague las demás.

**Alternatives considered**: **una sola llamada con todas las métricas.** Se descarta: un solo
nombre que Meta no acepte para ese tipo devuelve un error y ninguna cifra.

## R7. Qué publicación se puede abrir, y la publicación borrada

**Decision**:

- **Instagram**: `GET /cuentas/{igId}/publicaciones/{mediaId}`. El `igId` tiene que estar entre las
  cuentas que lee la clave (404 si no, como el resumen), y el `owner.id` del objeto tiene que ser
  ese `igId` (404 si no). Así la ficha no abre publicaciones de otras cuentas con la clave del
  equipo.
- **Facebook**: `GET /paginas/{paginaId}/publicaciones/{postId}`. La página tiene que estar entre las
  que lee la clave, y el `postId` tiene que empezar por `{paginaId}_`, que es como Meta escribe los
  ids de las publicaciones de una página.
- **Validación de los ids**: `igId` y `paginaId` solo dígitos; `mediaId` y `postId` con
  `^[A-Za-z0-9_-]{1,80}$`, para que el falso de la 006 (con ids como `uno-1`) siga sirviendo. Si no,
  400.
- **La publicación borrada**: Meta responde con el código 100 y el subcódigo 33. Ese error **no es
  un `FalloMeta`** (si lo fuera, la caché enseñaría la copia de algo que ya no existe): es
  `PublicacionNoExiste`, y la API responde 404 con `codigo: PUBLICACION_NO_EXISTE`. Meta da ese
  mismo error cuando falta un permiso, así que el texto dice «ya no existe en la red o la clave ya
  no puede leerla», sin afirmar más de lo que se sabe.

**Rationale**: la ficha solo debe abrir lo que la sección enseña. Separar «ya no existe» de «Meta
falló» evita enseñar una copia de algo borrado.

## R8. La caché de las fichas y su copia

**Decision**: `CacheRedes` se amplía, sin cambiar lo que ya hace:

- **Claves nuevas en memoria**: `paginas`, `publicaciones:fb:{paginaId}`, `ficha:ig:{mediaId}`,
  `ficha:fb:{postId}` y `resumen:fb:{paginaId}:{dias}`, con los mismos 10 minutos y un cálculo por
  clave.
- **«Actualizar» en la ficha** (`actualizar=true`) olvida solo esa ficha (FR-007).
- **Dónde va la copia**: las claves de la 006 (`cuentas` y `resumen:{igId}:{dias}`, con el igId en
  dígitos) a `redes_copia`; las demás, también `resumen:fb:…`, a `redes_copia_detalle`. Lo decide la
  clave, en un solo método con su prueba.
- **Qué ficha se guarda como copia**: la que no tiene ninguna cifra con `FALLO_META`, o cualquiera
  si todavía no hay copia de esa publicación. Así una ficha a medias no pisa una completa. **El
  resumen de una página sigue la misma regla** (decisión del dueño del 13/10, fase 7): si algún grupo
  quedó en `FALLO_META`, se enseña, pero no pisa la copia completa.
- **Limpieza de la memoria**: al guardar una entrada se quitan las caducadas. Con fichas, el mapa
  pasa de unas decenas de claves a unos cientos.

**Rationale**: es el mismo mecanismo de la 006, con dos ajustes que piden las fichas: muchas más
claves y fichas parciales.

## R9. Las cifras de Facebook por publicación

**Decision**: **siempre con la clave de la página** (R3; con la del usuario del sistema, Meta da 190
o 210, V6), como en Instagram, **el objeto** y **grupos de métricas en paralelo**:

| Grupo | Qué pide | Cuándo |
|---|---|---|
| Objeto | `id,created_time,message,permalink_url,full_picture,status_type,parent_id,attachments{media_type,type,target,media,subattachments},shares,comments.summary(true).limit(0),reactions.summary(true).limit(0)` | Siempre |
| Base | `post_media_view,post_total_media_view_unique,post_clicks,post_clicks_by_type,post_reactions_by_type_total`, con **`period=lifetime`** | Siempre, salvo compartidas |
| Público, seguidores | `post_media_view` con `breakdown=is_from_followers` | Siempre, salvo compartidas (V4: valores `"1"` y `"0"`) |
| Público, anuncios | `post_media_view` con `breakdown=is_from_ads` | Siempre, salvo compartidas (V4: valores `"0"` y `"1"`) |
| Video | `post_video_avg_time_watched,post_video_views,post_video_view_time` | Videos (V7) |
| Video por público | `post_video_view_time_by_age_bucket_and_gender,post_video_view_time_by_country_id` | Videos |

- **`period=lifetime`** (V13): sin él, `post_total_media_view_unique` devuelve dos entradas, la de
  toda la vida y una `day` que vale 0. Por eso el grupo base se pide con `period=lifetime`, y **de
  cada métrica se toma la entrada `lifetime`**; si Meta da una sola, esa. Nunca la `day`.
- **Público**: `is_from_followers` `"1"` es «de seguidores» y `"0"` «de otras personas»;
  `is_from_ads` `"0"` es «orgánicas» y `"1"` «de anuncios». En el `Desglose` van como `seguidores`/
  `otros` y `organico`/`anuncios`. Un valor que Meta no dé no se rellena con 0.
- **Interacciones** = reacciones + comentarios + compartidos, **solo si están reacciones y
  comentarios** (los compartidos siempre están: ver abajo). Si falta alguna, la cifra es «No
  disponible» y dice cuál falta. La ficha dice que es una suma (FR-021).
- **Clics en total**: `post_clicks` (lo que la ficha enseña como «Clics»).
- **Clics en el enlace**: **«No disponible»** con el motivo `SIN_CONFIRMAR` hasta que una respuesta
  real con una publicación con enlace confirme el nombre del tipo (V3 sigue abierta). El código
  **no** da por supuesto `link clicks`. En el sondeo solo salieron `other clicks` y `photo view`, y
  `{}` sin clics. Decisión del dueño del 12/10.
- **Compartidos**: el campo `shares.count`. **Si Meta no trae `shares`, es 0** (V8 y decisión del
  dueño del 12/10): en 102 publicaciones nunca llegó `shares.count` con 0, solo 1, 2, 3, 5 y 9.
- **Guardados y Seguidores**: siempre «No disponible en Facebook» (motivo `RED`).
- **Desglose por edad y sexo, y por país**: se llaman «tiempo visto» (FR-022). Si Meta no los da por
  tener menos de 100 personas, el motivo es `MINIMO_PERSONAS`. Del país se enseñan los primeros.
- **Compartida de otra página** (`parent_id`): no se piden las métricas. Todas las cifras salen con
  el motivo `COMPARTIDA` y la ficha lo dice (FR-023). El sondeo no vio ninguna (V8); la regla se
  queda como se diseñó y se prueba con el falso.
- **Los reels de Facebook**: en estas páginas no salió ningún reel como tipo propio (V7). Los videos
  llegan con `status_type=added_video` y el adjunto `video_inline`, y sus cifras salen con los grupos
  de video de la publicación. Si un día aparece un reel, lo que solo da `video_insights` sale con el
  motivo `PERMISO`, porque el dueño decidió no pedir `pages_manage_engagement`.
- **El tipo** sale del primer adjunto (`attachments.data[0].type`) y de `status_type`. Adjuntos
  vistos en el sondeo: `album`, `photo`, `video_inline`, `event`, `cover_photo` y `profile_media`.

  | Adjunto (o `status_type`) | Tipo | Medios |
  |---|---|---|
  | `photo`, `cover_photo`, `profile_media` | `FOTO` | La imagen |
  | `album` | `FOTO` | Las imágenes de `subattachments`, una a una como un carrusel |
  | `video_inline`, `video`, o `status_type=added_video` | `VIDEO` | La miniatura |
  | `event` | `EVENTO` | La imagen del evento, si la hay |
  | `share` (no visto; es el de los enlaces según la documentación) | `ENLACE` | La imagen, si la hay |
  | Sin adjunto | `TEXTO` | Ninguno |
  | Cualquier otro | `OTRO` | La imagen, si la hay |

  `REEL` sigue en la lista para el falso y para el día que Meta dé un reel propio, pero el lector
  real no lo produce hasta verlo en una respuesta.
- **Página sin `ANALYZE`**: las cifras salen con el motivo `PERMISO` («falta el permiso de
  estadísticas para esta página»), y la vista previa se ve.
- **La lista de Contenido**: **`/{paginaId}/posts`** (V6: `published_posts` responde igual; se usa
  `posts`) con `limit=25` y los campos del objeto, más `post_media_view,post_total_media_view_unique,
  post_clicks` de cada una con `period=lifetime`, con 5 a la vez. Los compartidos ausentes son 0. El
  orden lo hace la consola, como el de Instagram: por fecha, la más nueva arriba, o por espectadores
  si la persona lo elige (R10, quinta ronda del 13/10).
- **Las retiradas no se piden**: `post_impressions_unique` y sus variantes,
  `post_video_views_unique` y sus variantes, ni `post_impressions` (V5: código 100).

**Rationale**: el mismo patrón que Instagram (R6), con lo que la spec y su anexo dicen de Facebook.

## R10. La ficha en la consola

**Decision**:

- **El panel**: un componente nuevo, `features/redes/ficha-publicacion.ts`, un `<aside>` con
  `aria-labelledby` en su título. **No es modal**: la lista sigue usable al lado.
  - Al abrirse, el foco va al título del panel. Con Escape o «Cerrar», el panel se cierra y el foco
    vuelve al botón de la fila (FR-002).
  - Tocar otra fila cambia la ficha sin cerrar el panel.
  - **A 1366 px o más**, la pestaña Contenido pasa a dos columnas: la lista y el panel, de unos
    30 rem (FR-003). Por debajo, el panel tapa la lista, fijo a la derecha y a todo el alto.
  - La lista no se vuelve a pintar al abrir la ficha, así que no pierde el desplazamiento (SC-004).
- **La fila**: el texto de cada publicación pasa a ser un `<button>` que abre la ficha, con
  `aria-current="true"` en la elegida. Ya no es un enlace a Instagram: el enlace va dentro de la
  ficha (FR-001 y FR-004).
- **El orden de la lista** (quinta ronda, 13/10; FR-035): por fecha, la más nueva arriba, en las
  dos redes. Junto al título, dos botones con `aria-pressed` y el estilo `.chip` de los del periodo:
  «Más recientes» y «Más alcance» (Instagram) o «Más espectadores» (Facebook). El título y el
  `aria-sort` de la columna siguen al orden. La elección se recuerda en `crm.redes.orden.instagram`
  y `crm.redes.orden.facebook` (`fecha` o `cifra`), leídas con `try/catch` como las demás
  comodidades de la sección; sin almacenamiento, por fecha. Una página sin «Estadísticas» va siempre
  por fecha y sin los botones. Las filas se mueven con `track`, no se vuelven a crear, y la lista
  compacta (ficha al lado) deja el texto, su tipo y su fecha debajo, y una sola cifra: el alcance o
  los espectadores.
  - *Alternativa descartada*: cabeceras de columna que ordenan al tocarlas. Más difíciles de ver y
    de tocar para el equipo; con la ficha al lado, la columna de la fecha ni se ve.
- **Las partes de la ficha**:
  - `ficha-instagram.ts` y `ficha-facebook.ts`: las cifras por partes, en listas `<dl>`;
  - `vista-previa-publicacion.ts`: el texto completo como texto, la imagen o la miniatura con
    `referrerpolicy="no-referrer"`, el carrusel una a una con «Anterior» y «Siguiente», «Imagen no
    disponible» si no carga y el enlace a la red en otra pestaña;
  - `core/redes/ficha.ts`: funciones puras para los textos de «No disponible» por motivo, los
    tiempos en segundos o minutos y el aviso de menos de 48 horas.
- **Una línea fija** dice qué no da Meta en esa red (FR-006). No se dibuja ninguna gráfica vacía.
- **El aviso de menos de 48 horas** lo calcula la consola con `publicadaEn` y la hora actual, así
  vale también para una copia.
- **El selector** pasa a tener dos `<optgroup>`, «Instagram» y «Facebook» (FR-017). Se recuerda en
  `crm.redes.cuenta` como `ig:{id}` o `fb:{id}`. Un valor de solo dígitos (el de la 006) se lee
  como `ig:`.
- **Resumen con una página**: un componente nuevo, `features/redes/resumen-pagina.ts` (R12). ~~Un
  aviso de «todavía no está» con un botón a Contenido~~: sustituido por la tercera ronda del dueño
  (12/10).
- **Los tamaños**: letra base de 16 px (`--fs-base`), mínima de 14 (`--fs-xs`), controles de 40 px
  con ratón y 44 px con el dedo (`@media (pointer: coarse)`), y los colores de los tokens. Si se
  añade un par de tokens, va a `shared/ui/contraste.spec.ts`.

**Rationale**: un panel no modal es lo que pidió el dueño («sin salir de la lista»), y devolver el
foco a la fila es lo que lo hace usable con el teclado.

**Alternatives considered**:
- **Un `<dialog>` modal.** Se descarta: tapa la lista y obliga a cerrar para cambiar de publicación.
- **Una ruta propia para la ficha** (`/redes/publicacion/:id`). Se descarta: el dueño pidió no salir
  de la lista.

## R11. Las imágenes de Meta en la consola

**Decision**: las imágenes (`media_url`, `thumbnail_url`, `full_picture`, `picture`) se pintan
directamente desde el CDN de Meta, con `referrerpolicy="no-referrer"`, como la foto de perfil de la
006. Se comprobó que **no hay CSP** en `deploy/Caddyfile`, `crm-ui/src/index.html` ni Spring, y que
el service worker no cachea otros orígenes. Si una URL caducó (vienen firmadas), `(error)` cambia
la imagen por «Imagen no disponible» y el enlace a la red sigue. Si Meta no da la imagen (por
derechos de autor, o porque falta `media_url`), la vista previa lo dice y enseña el texto.

**Si algún día se añade una CSP**, tendrá que permitir `img-src` de `*.fbcdn.net` y
`*.cdninstagram.com`. Se apunta en el plan.

**Alternatives considered**: **pasar las imágenes por el servidor.** Se descarta, como en la 006:
añade una ruta y descargas, y ningún requisito lo pide.

## R12. El Resumen de una página de Facebook (tercera ronda, 12/10)

**Decision**: lectura en vivo con caché, como el Resumen de Instagram de la 006, sin foto diaria
propia.

**Las métricas** (documentación oficial consultada el 12/10/2026; las fuentes están en el anexo de
la [spec](spec.md)). Solo las que la referencia de `insights` da como vigentes y que **no** están en
la página de métricas retiradas. **Todas confirmadas en el sondeo** (V12–V15, Renaser Consulting),
**con la clave de la página**: con la del usuario del sistema, Meta da 190 «must be called with a Page
Access Token».

| Indicador | Métrica | Cómo se pide | Cómo se calcula |
|---|---|---|---|
| Visualizaciones | `page_media_view` | `period=day`, de `desde − días` a `hasta` (hasta 60 días en una llamada) | Suma de los días de cada periodo |
| Espectadores | `page_total_media_view_unique` | `period=week`, el valor que acaba en `hasta` (y en `desde` para el anterior) | **Solo en 7 días.** En 14 y 30: «No disponible para este periodo» (FR-029). Nunca suma de días |
| Interacciones con publicaciones | `page_post_engagements` | `period=day` | Suma |
| Visitas a la página | `page_views_total` | `period=day` | Suma |
| Reproducciones de 3 s | `page_video_views` | `period=day` | Suma |
| Tiempo de video visto | `page_video_view_time` | `period=day` | Suma, en milisegundos |
| Clics en botones y contacto | `page_total_actions` | `period=day` | Suma |
| Seguidores ganados / perdidos | `page_daily_follows_unique` / `page_daily_unfollows_unique` | `period=day` | Suma de días. Son eventos de seguir y dejar de seguir, y Meta los da por día; se dice en la pantalla que son estimados. Neto = ganados − perdidos |
| Reacciones por tipo | `page_actions_post_reactions_total` | `period=day` | Cada día es un objeto por tipo (`like`, `love`, `wow`, `haha`, `sorry`, `anger`), y `{}` el día sin reacciones (V12). Suma por tipo; un tipo que no sale un día no suma nada ese día |
| Público | `page_media_view` con `breakdown=is_from_followers` y con `breakdown=is_from_ads` | `period=day` | Suma por valor del desglose (`"1"`/`"0"`, V13) |
| Seguidores por país | `page_follows_country` | El último valor | Los 10 primeros. **Si Meta responde vacío** (`[]`, como en Renaser Consulting con 23 seguidores, V14), motivo `SIN_DATO`: «Meta no da este dato para esta página» (decisión del dueño del 12/10). Nunca un país inventado |
| Seguidores hoy | Campo `followers_count` de la página | `GET /{pagina}?fields=followers_count,name,picture{url}` | Total actual, sin variación (V14) |

- **Grupos y llamadas**: igual que en la ficha (R6 y R9), una llamada por grupo con la clave de la
  página, como mucho 5 a la vez. Un grupo que falla deja sus indicadores en «No disponible» con
  `FALLO_META` y el resto se ve. Son unas 7 llamadas por resumen: entra de sobra en los 30 s de la
  006 (SC-011). El sondeo pidió cada métrica en su propia llamada, con 60 días y `period=day`, y
  todas respondieron con 60 valores (V12).
- **Las reacciones vacías**: si en todo el periodo los días llegan como `{}`, el desglose va con la
  lista vacía y **sin** motivo: Meta sí respondió y dice que no hubo reacciones. La pantalla lo dice
  («Sin reacciones en el periodo»), sin dibujar un donut vacío.
- **Los espectadores de 30 días**: «No disponible para este periodo» (decisión del dueño del 12/10,
  pregunta 4 del plan). Meta da los de 28 días, pero son otro periodo.
- **Lo que no se usa**: `fan_count` (la página lo da, V14, pero son los «me gusta» de la página, que
  FR-033 deja fuera) ni las retiradas (`page_fans`, `page_impressions` y `page_impressions_unique`
  dan código 100, V15).
- **Periodos**: los de la 006 (`ResumenesDeCuenta.PERIODOS`: 7, 14 y 30), móviles hasta ahora, y el
  anterior de la misma duración. Meta da los días por su fin (`end_time`), en la hora del Pacífico:
  la serie se pinta con la fecha que da Meta, igual que la de Instagram, y se dice «días de Meta».
- **Sin la tarea ANALYZE**: el servicio no llama a las estadísticas y responde con el aviso
  `SIN_PERMISO_ESTADISTICAS` (FR-034). La cabecera (nombre, foto, seguidores) sí se ve.
- **Retiradas**: una constante con las métricas retiradas que nombra el anexo, y una prueba,
  `MetricasRetiradasTest`, que comprueba que ninguna métrica que piden `LectorFacebookMeta` y
  `LectorInstagramMeta` está en esa lista (SC-010). **Para Instagram, la prueba arranca marcando
  como excepción conocida `profile_views` y `website_clicks` del resumen de la 006** (R13), para no
  arreglarlo aquí sin querer: la excepción queda escrita y visible.
- **La pantalla**: `features/redes/resumen-pagina.ts`, con las mismas piezas que el Resumen de
  Instagram (`shared/ui/indicador.ts`, `shared/graficos/linea.ts`, `donut.ts` y
  `barras-embudo.ts`), y sus cálculos puros en `features/redes/resumen-pagina-datos.ts`, como
  `resumen-redes-datos.ts`. La línea de FR-033 dice qué no da Meta.
- **Lo que no tiene**: conversaciones de Messenger (piden `pages_messaging`), embudo de conversión
  (era de Instagram y del CRM), alcance por formato y los demográficos por edad y sexo, retirados.

**Rationale**:
- La 006 lee el resumen de Instagram en vivo con caché y copia; hacer lo mismo con las páginas
  mantiene un solo modelo mental y no necesita tareas programadas.
- Meta guarda las series diarias de la página, así que una foto diaria propia no añadiría datos que
  Meta no dé, y sí una tarea programada y una tabla más.
- No sumar personas distintas es la única forma honesta de dar «espectadores»: un mismo usuario
  visto cinco días contaría cinco veces.

**Alternatives considered**:
- **Una foto diaria propia** (una fila por página y día, con una tarea programada). Se descarta: es
  más código, una tabla con historia y una tarea que puede fallar en silencio, para datos que Meta
  ya da por rango.
- **Dar los espectadores de 28 días en el periodo de 30.** Se descarta: son periodos distintos y la
  pantalla diría «30 días». Lo decidió el dueño el 12/10.
- **Sumar los espectadores diarios.** Se descarta: daría un número mayor que el real (FR-029).

## R13. Lo que se encontró de paso: métricas retiradas en el resumen de la 006

**Riesgo, sin arreglar aquí**: `LectorInstagramMeta.METRICAS_TOTALES` todavía pide
`profile_views` y `website_clicks` en `GET /{ig}/insights` de la cuenta. Las dos figuran como
retiradas en el registro de cambios de Instagram. Si Meta deja de aceptarlas, **la llamada entera
de totales falla** y el Resumen de la 006 se queda sin los 13 totales (o enseña la copia).

- **No se toca en esta spec**: es el Resumen, no la ficha, y cambiarlo cambia cifras que el equipo
  ya mira.
- **Qué hacer**: una tarea aparte (fuera de esta spec) que confirme con una llamada real si Meta
  todavía las acepta, y si no, que las quite o las pida en una llamada separada.
- **La refactorización de R3 no cambia la lista de métricas.**

---

## Resultados de las llamadas reales

> Se rellena en la fase 1 de [tasks.md](tasks.md) (T001–T007), con la clave nueva. **Solo se apunta
> lo que se vio en una respuesta real**: nombres de métricas, forma del JSON y códigos de error.
> **Nunca** una clave, ni la de la página, ni una URL con `input_token`.

| # | Resultado | Fecha | Quién |
|---|---|---|---|
| V1 | Sí. `debug_token`: válida, tipo SYSTEM_USER, app «Renaser Command Center», `expires_at` 0 y `data_access_expires_at` 0 (no vence). Scopes: read_insights, pages_show_list, ads_read, business_management, instagram_basic, instagram_manage_insights, instagram_content_publish, instagram_manage_messages, pages_read_engagement, pages_read_user_content, pages_manage_posts, public_profile. Los `granular_scopes` no limitan a ciertas cuentas. Lee Paraíso de Renaser; **Renaser Experience no sale**. La clave de producción (comprobada el mismo día) solo tiene pages_show_list, business_management, instagram_basic, instagram_manage_insights, instagram_manage_messages, pages_read_engagement y public_profile. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V2 | Sí. Klein Merma sale con ANALYZE y CREATE_CONTENT (con @kelin.merma). | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V3 | **Sin cerrar.** Ninguna de las 102 publicaciones de Renaser Consulting y Centro Renaser es un enlace (adjuntos: album, photo, video_inline, event, cover_photo, profile_media). Tipos vistos en `post_clicks_by_type`: `other clicks` y `photo view`; sin clics, `{}`. Falta una publicación con enlace para ver el nombre del tipo. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V4 | Sí, en publicaciones y en la página: `breakdown=is_from_followers` da los valores `"1"`/`"0"` y `breakdown=is_from_ads` da `"0"`/`"1"`. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V5 | Sí. `post_impressions` y `post_impressions_unique` dan HTTP 400, código 100. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V6 | `/{pagina}/posts` y `/{pagina}/published_posts` **piden la clave de la página**: con la del usuario del sistema dan 190 (subcódigo 2069032) y 210 («A page access token is required»). Con la de la página, las dos responden igual. `pages_read_user_content` está concedido; no se pudo probar sin él. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V7 | En estas dos páginas no salió ningún reel como tipo propio: los videos llegan con `status_type=added_video` y el adjunto `video_inline` (48 de 76). Sus cifras salen con los grupos de video de la publicación. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V8 | `shares` solo aparece cuando hay compartidos: en 102 publicaciones nunca llegó `shares.count` 0 (valores vistos: 1, 2, 3, 5 y 9; Renaser Consulting, 0 de 36). Se toma **ausente = 0**. Ninguna publicación tenía `parent_id`: no se vio una compartida de otra página. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V9 | Sí, con limitaciones (escuela_renaser y renaser.consulting): `reposts` y `total_views`/`total_likes`/`total_comments` responden en imagen, carrusel y reel. `follows,profile_visits` y `profile_activity` (con `breakdown=action_type`) responden en imagen y carrusel; en reel, error 100 «does not support … for this media product type». `ig_reels_avg_watch_time`, `ig_reels_video_view_total_time` y `reels_skip_rate` (un porcentaje, p. ej. 83.3) solo en reel. `facebook_views` respondió en una imagen (publicada también en Facebook); en las demás, HTTP 400, código -1, subcódigo 2207086, mensaje «Fatal». `crossposted_views`: error 100 en imagen y carrusel, y el mismo «Fatal» 2207086 en reel. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V10 | El objeto trae `owner`, `like_count` y `comments_count` en las 6 publicaciones vistas. No había ninguna con los me gusta ocultos para ver si falta `like_count`. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V11 | Sí. `me/accounts` da `tasks` y `picture{url}` en las 5 páginas con la clave del usuario del sistema. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V12 | Sí (Renaser Consulting, `period=day`, `since`/`until` de 60 días, **clave de la página**): responden con 60 valores `page_media_view`, `page_post_engagements`, `page_views_total`, `page_video_views`, `page_video_view_time`, `page_total_actions`, `page_daily_follows_unique`, `page_daily_unfollows_unique` y `page_actions_post_reactions_total` (un objeto por tipo; vacío `{}` sin reacciones). Con la clave del usuario del sistema: 190 «must be called with a Page Access Token». | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V13 | Sí. `page_total_media_view_unique` responde con `day`, `week` y `days_28`, y `page_media_view` con los desgloses `is_from_followers` e `is_from_ads` a nivel de página. En las publicaciones, `post_total_media_view_unique` sin `period` devuelve dos entradas (`lifetime` y `day`); hay que pedir `period=lifetime` (el `day` sale en 0). | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V14 | `page_follows_country` responde, pero **vacío** (`[]`) en `lifetime` y en `day` para Renaser Consulting (23 seguidores). La página da `followers_count` (23) y `fan_count`. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V15 | Sí. `page_fans`, `page_impressions` y `page_impressions_unique` dan HTTP 400, código 100. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |
| V16 | Sí. La clave nueva conserva `instagram_manage_messages`. | 12/10/2026 | Coordinador, con el dueño (GET, clave nueva en el `.env` local, sin imprimirla) |

### Cierre del sondeo (T008, 12/10/2026)

Lo que cambió en el diseño con estos resultados, y las decisiones del dueño del mismo día:

- **La clave de la página es obligatoria** para las publicaciones de una página, sus estadísticas y
  las de la página (V6, V12). Se pide en cada lectura y solo vive en memoria (R3). Un 190 con el
  subcódigo 2069032 no es una clave vencida (R3).
- **La arista es `/{pagina}/posts`** (R9).
- **`post_total_media_view_unique` se pide con `period=lifetime`** y se toma la entrada `lifetime`
  (V13, R9).
- **Clics en el enlace**: «No disponible» (`SIN_CONFIRMAR`) hasta ver el tipo en una respuesta real;
  la ficha enseña los «Clics» totales (`post_clicks`). V3 sigue abierta.
- **Compartidos ausentes = 0** en Facebook (V8, R9).
- **Los tipos de Facebook** salen de los adjuntos vistos, con `EVENTO` y `OTRO` añadidos (R9).
- **Instagram**: el perfil y las acciones no se piden en reels; el «Fatal» 2207086 de
  `facebook_views` es `SIN_DATO`, no `FALLO_META`; `crossposted_views` no se pide;
  `reels_skip_rate` es un porcentaje (R6).
- **Seguidores por país vacíos**: `SIN_DATO`, «Meta no da este dato para esta página» (R12).
- **Anuncios ausentes = 0** (13/10, coordinador): en `is_from_ads` de `page_media_view` y `post_media_view`, con la parte orgánica (`"0"`) y sin la de anuncios (`"1"`), «anuncios» es 0, como `shares` en V8; sin ninguna de las dos se queda el motivo (R9, R12).
- **Permisos de Facebook que se comprueban**: `pages_show_list`, `pages_read_engagement`,
  `read_insights` y `pages_read_user_content` (R5).
- **Migración V28**: sí. **Espectadores de 30 días**: «No disponible» (R4, R12).
- **Producción**: su clave no tiene `read_insights`, `pages_read_user_content` ni `ads_read`; T055
  (la clave nueva en producción) sigue como estaba.
