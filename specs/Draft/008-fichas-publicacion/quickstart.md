# Quickstart: validar las fichas y las páginas de Facebook de punta a punta

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-12

Esta guía es para validar, no para implementar. Las rutas están en
[contracts/redes-fichas-api.yaml](contracts/redes-fichas-api.yaml) y los datos, en
[data-model.md](data-model.md).

## Antes de empezar

1. **Respalda la base local** antes de correr las pruebas con `@PostgresDisponible`, porque usan la
   misma base de desarrollo (`localhost:5434`) y la vacían. En producción, la migración solo se
   aplica después de un respaldo (constitución VI).
2. **Arranca el backend con el perfil `dev`.** `renaser.redes.modo` es `fake`: los lectores falsos
   dan dos cuentas de Instagram y dos páginas de Facebook **ficticias**.
3. **Arranca la consola** en el puerto 4200.
4. **La clave real** solo la pone el dueño (o quien él diga) en el entorno de su terminal o en el
   servidor. **Nunca** va a un archivo del repositorio, a una prueba, a un registro, a una incidencia
   ni al chat.

## 1. Sondeo con la clave real

Es la fase 1 de [tasks.md](tasks.md) (T001–T008): confirma lo que la documentación no basta para
saber (research R0, V1–V16). **Todo son GET.** Se hace una vez, cuando exista la clave nueva.

**Cómo meter la clave sin que quede escrita**: en la terminal, `read -rs RENASER_REDES_META_TOKEN`
y pegarla (no se ve ni queda en el historial), y después `export RENASER_REDES_META_TOKEN`. Para que
la clave no aparezca tampoco en la lista de procesos, cada llamada pasa la cabecera a `curl` por la
entrada estándar (`curl -K -` con `header = "Authorization: Bearer …"`), y `debug_token` pasa
`input_token` con `--data-urlencode input_token@-`. La clave de una página, si hace falta, se guarda
en una variable con `jq -r .access_token` y **nunca se imprime**.

| # | Llamada (todas a `https://graph.facebook.com/v26.0`) | Qué se apunta |
|---|---|---|
| V1 | `GET /debug_token` | La lista `scopes` y si vence. **No** el resto del JSON |
| V2, V11 | `GET /me/accounts?fields=id,name,tasks,picture{url}&limit=100` | Qué páginas salen (nombre), si Klein Merma está y si tiene `ANALYZE` |
| V6 | `GET /{pagina}/posts?fields=id,created_time,status_type,parent_id&limit=5` y `GET /{pagina}/published_posts?…` | Si responden, y el error si no |
| V3 | `GET /{post-con-enlace}/insights?metric=post_clicks_by_type` | Los nombres de los tipos de clic |
| V4 | `GET /{post}/insights?metric=post_media_view&breakdown=is_from_followers` (y `is_from_ads`) | Si responde y su forma |
| V5 | `GET /{post}/insights?metric=post_impressions` | El error que da |
| V7 | Un reel de la página en `/posts` y `GET /{reel-post}/insights?metric=post_media_view,post_video_avg_time_watched` | Si sale y qué responde |
| V8 | El objeto de una publicación sin compartidos y de una compartida de otra página, con `shares,parent_id,status_type` | Si `shares` falta, y cómo se marca la compartida |
| V9 | `GET /{ig-media}/insights?metric=…` de un post, un carrusel y un reel, un grupo por llamada (research R6) | Qué grupo responde y qué error da `follows` en un reel |
| V10 | `GET /{ig-media}?fields=owner,like_count` | Si viene `owner`, y si falta `like_count` con me gusta ocultos |
| V12 | `GET /{pagina}/insights?metric=page_media_view,page_post_engagements,…&period=day&since=…&until=…` (60 días), un grupo por llamada, primero con la clave del usuario del sistema y, si Meta pide la de la página, con ella | Qué métrica responde, su forma y qué clave hace falta |
| V13 | `GET /{pagina}/insights?metric=page_total_media_view_unique&period=week` (y `days_28`); `page_media_view` con cada desglose | Si responden |
| V14 | `GET /{pagina}/insights?metric=page_follows_country` y `GET /{pagina}?fields=followers_count` | Si existen y su forma |
| V15 | `GET /{pagina}/insights?metric=page_fans` (y `page_impressions`, `page_impressions_unique`) | El error que dan |
| V16 | De V1: si están los permisos de las conversaciones de Instagram | Sí o no |

**Lo que se apunta** va a la tabla «Resultados de las llamadas reales» de
[research.md](research.md#resultados-de-las-llamadas-reales): nombres de métricas, la forma del JSON
(con los números cambiados si se quiere) y los códigos de error. **Nunca** una clave ni una URL con
`input_token`. Si algo contradice el diseño, se corrige `data-model.md` o el contrato **antes** de la
tarea que lo usa.

## 2. Pruebas automáticas

Las tres tienen que pasar antes de publicar:

```bash
DATABASE_URL='jdbc:postgresql://localhost:1/nada' ./mvnw -q verify
```
```bash
cd crm-ui && npx ng test --watch=false
```
```bash
cd e2e/maestro && ~/.maestro/bin/maestro test --headless --test-output-dir capturas .
```

Maestro necesita la consola en el puerto 4300 y el backend `dev` (ver
[e2e/maestro/README.md](../../../e2e/maestro/README.md)). El flujo de esta spec es
`e2e/maestro/10-redes-ficha.yaml` (T049): la ficha de Instagram, la de Facebook y el Resumen de una página
con los lectores falsos.

Al contar las pruebas de Maven, suma solo los informes de esta ejecución.

Lo que deben cubrir:

| Suite | Qué comprueba |
|---|---|
| `ClienteGraphMetaTest` | Solo GET; la clave en la cabecera y nunca en la URL (salvo `debug_token`); los reintentos con 4, 17, 32, 613 y 80001; el 190; el 100/33 como `PublicacionNoExiste`; `borrar()` de las dos claves |
| `SoloLecturaMetaTest` | ArchUnit: en `redes`, solo `ClienteGraphMeta` usa un cliente HTTP, y solo llama a `get()` (research R1) |
| `MetricasRetiradasTest` | Ningún lector pide una métrica retirada del anexo de la spec, salvo la excepción escrita del resumen de la 006 (SC-010) |
| `LectorInstagramMetaTest` | Lo de la 006, sin cambios, tras la refactorización |
| `LectorInstagramMetaFichaTest` | Con un Meta simulado: los grupos por tipo, la parcial con `FALLO_META`, la antigua, los me gusta ocultos, la promoción, la de otra cuenta y la borrada |
| `LectorFacebookMetaTest` | Las páginas y sus permisos, las 25 publicaciones, la ficha (foto, video, compartida, reel, sin ANALYZE, menos de 100) y el resumen de la página (sumas, espectadores solo en 7 días, grupos que fallan) |
| `Lector*FalsoTest` | Que los falsos dan lo que prometen y simulan los fallos |
| `CacheRedesTest` | Lo de la 006, más las claves nuevas, la tabla de cada clave, la ficha parcial que no pisa la completa y la limpieza de caducadas |
| `RedesAdminIT` | Las rutas nuevas con MockMvc: 400, 404, la caché y `actualizar`, la copia, el 502 y el 503, `faltanFacebook` sin romper Instagram, y que **ninguna respuesta lleva la clave** |
| `ClavesNoSeFiltranIT` | Con los lectores reales contra un Meta simulado que repite la clave en sus errores: recorre todas las rutas, con Meta bien y con cada fallo, y busca las dos claves en las respuestas, en `redes_copia`, en `redes_copia_detalle`, en la salida, en las excepciones de los lectores y en las URL pedidas a Meta (SC-006) |
| `MigracionRedesDetalleIT` | La tabla nueva, su CHECK, y que `redes_copia` no cambió |
| `EstructuraModulithTest` | El módulo `redes` respeta las fronteras |
| `core/redes/*.spec.ts` | La API nueva, los textos de «No disponible» por motivo, los tiempos en s o min, el aviso de 48 h |
| `features/redes/*.spec.ts` | El panel (abrir, cambiar, cerrar con Escape y foco de vuelta), las fichas, la vista previa, el selector agrupado, Contenido de una página y el resumen de una página |

## 3. Recorrido a mano con los lectores falsos

Hazlo en 1366 × 768 y en 1920 × 1080, en tema claro y oscuro, con el teclado y con el ratón.

1. **Ficha de Instagram (historia 1).**
   - En Contenido, toca un post: se abre la ficha a la derecha, la fila queda marcada y la lista no
     se mueve.
   - Toca otro: la ficha cambia sin cerrarse. Pulsa Escape: se cierra y el foco vuelve a la fila.
   - En un reel: está la reproducción, y el perfil y los seguidores dicen «No disponible para este
     tipo».
   - En el carrusel: las imágenes pasan una a una con «Anterior» y «Siguiente».
   - En la antigua: la vista previa, los me gusta y los comentarios, y el aviso de que Meta ya no
     guarda sus estadísticas.
   - En una de hace menos de 48 horas: el aviso.
   - «Actualizar» cambia la hora de lectura.
2. **Páginas (historia 2).** El selector tiene dos grupos. Elige «Página de prueba uno»: Contenido
   enseña sus publicaciones, la más nueva arriba; «Más espectadores» las ordena por espectadores y
   «Más recientes» vuelve (FR-035). Recarga la página: sigue elegida, con el orden que quedó. El modo «faltan
   permisos de Facebook» del falso solo se enciende desde las pruebas (`simular()`; lo recorre
   `RedesAdminIT`): no hay páginas, el aviso dice cuáles faltan e Instagram funciona.
3. **Ficha de Facebook (historia 3).** Una foto: «Veces que se guardó» y «Seguidores» dicen «No
   disponible en Facebook». Un video: la reproducción y el tiempo visto por edad y sexo y por país.
   El de menos de 100 personas: el aviso. La compartida: el aviso, sin ceros.
4. **Resumen de una página (historia 4).** Con 7 días: los indicadores con variación, espectadores
   con valor, la serie, las reacciones y el público. Con 30 días: espectadores «No disponible para
   este periodo». «Página de prueba dos» (sin ANALYZE): el aviso de permiso y ninguna cifra.
5. **Fallos.** «Meta caída» del falso tampoco se enciende en `dev` (lo recorren `RedesAdminIT` y
   `ClavesNoSeFiltranIT`): la copia con su fecha y el motivo; sin copia, un error claro. A mano sí se ve
   la publicación borrada de los falsos (`uno-11` en Instagram, la portada en Facebook): «ya no existe
   en la red o la clave ya no puede leerla».
6. **La clave.** En la pestaña de red del navegador y en los registros del servidor no aparece
   ninguna clave.

## 4. Con la clave real (después de desplegar o en local con permiso del dueño)

- **SC-001 y SC-002**: un post, un carrusel y un reel de Instagram, y una foto y un video de una
  página, comparando cada cifra con la API (y con Business Suite, sabiendo que Business Suite enseña
  cosas que la API no da).
- **SC-007**: la ficha de una publicación de Klein Merma (si V2 confirma que la clave la lee) con el
  dueño.
- **SC-009**: el resumen de una página con 7 y con 30 días.
- **SC-003 y SC-011**: los tiempos, con y sin caché.
