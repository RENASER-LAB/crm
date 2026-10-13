# Data Model: Ficha de cada publicación en Redes sociales

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-12

## Qué cambia en la base

Hay **una migración**, solo aditiva y aplicada después de un respaldo (research R4):

- crea una tabla nueva, `redes_copia_detalle`;
- no cambia ninguna tabla ni restricción que ya exista (`redes_copia` sigue igual).

**El dueño dijo que sí a la migración el 12/10.** **El número es provisional**: en la rama es
`V26__redes_copia_detalle.sql`. Antes del PR se
renumera al primer número libre de `main` (hoy `main` llega a V23; la 005 usa V24 y V25,
`new-chatbot` V20–V26 y la 007 planea V27). Hay que añadir `redes_copia_detalle` a
`PruebaDeIntegracion.TABLAS`.

Lo que se lee de Meta (páginas, publicaciones, fichas, resúmenes) **no se guarda como datos
propios**. Solo se guarda la última respuesta buena, para enseñarla si Meta falla. Ninguna fila
lleva la clave de Meta ni la de una página.

---

## redes_copia_detalle

La última respuesta buena de Meta para las claves de caché que no caben en `redes_copia`.

| Campo | Tipo | Regla |
|---|---|---|
| `clave` | text, PK | Una de las de abajo |
| `datos` | text | El JSON de la respuesta tal como lo devuelve la API. Nunca lleva una clave de Meta |
| `generado_en` | timestamptz | Cuándo respondió Meta |

**Claves**:

| Clave | Qué guarda | Tipo de la API |
|---|---|---|
| `paginas` | La lista de páginas | `Paginas` |
| `publicaciones:fb:{paginaId}` | Las 25 publicaciones de una página | `PublicacionesPagina` |
| `ficha:ig:{mediaId}` | La última ficha buena de una publicación de Instagram | `FichaInstagram` |
| `ficha:fb:{postId}` | La última ficha buena de una publicación de Facebook | `FichaFacebook` |
| `resumen:fb:{paginaId}:{dias}` | El último resumen bueno de una página en 7, 14 o 30 días | `ResumenPagina` |

**Restricción**:

```text
CHECK (clave = 'paginas' OR clave LIKE 'publicaciones:fb:%' OR clave LIKE 'ficha:ig:%'
       OR clave LIKE 'ficha:fb:%' OR clave LIKE 'resumen:fb:%')
```

**Qué ficha se guarda** (research R8): la que no tiene ninguna cifra con el motivo `FALLO_META`, o
cualquiera si todavía no hay copia de esa publicación. **Lo mismo el resumen de una página**
(`resumen:fb:…`, decisión del dueño del 13/10): con algún grupo en `FALLO_META` no pisa una copia
completa. Las demás claves se guardan con cada respuesta buena, como en la 006.

**Crecimiento**: una fila por publicación cuya ficha se abrió, más una por página y periodo. Cientos
de filas al año; no se limpia en esta spec.

---

## Lo que se lee de Meta (no se guarda, salvo como copia)

Los tipos de la API, en [contracts/redes-fichas-api.yaml](contracts/redes-fichas-api.yaml). Como en
la 006, **lo que Meta no dio no es un 0**: o falta, o lleva su motivo.

### Cifra

Una cifra de la ficha o del resumen. **Lleva un valor o un motivo, nunca los dos ni ninguno.**

| Campo | Tipo | Regla |
|---|---|---|
| `valor` | número, nulo | Entero salvo los porcentajes. Tiempos en **milisegundos**. Los porcentajes llegan como los da Meta: `reels_skip_rate` `83.3` es el 83,3 % |
| `conPromocion` | número, nulo | Solo Instagram (FR-015): el total con la promoción, si Meta lo da y es distinto de `valor` |
| `motivo` | `Motivo`, nulo | Si no hay valor |
| `detalle` | texto, nulo | El mensaje de Meta sin la clave (con `FALLO_META`), o qué falta (con una suma incompleta) |

### Motivo

| Valor | En pantalla | Cuándo |
|---|---|---|
| `TIPO` | «No disponible para este tipo» | Meta no la da para ese tipo de publicación (perfil de un reel) |
| `RED` | «No disponible en Facebook» | Meta no la da en esa red (guardados de Facebook) |
| `ANTIGUEDAD` | «Meta ya no guarda sus estadísticas» | Publicación de más de dos años o anterior a la cuenta profesional |
| `PERMISO` | «Falta un permiso» + cuál | Página sin la tarea ANALYZE, o reel de Facebook sin `pages_manage_engagement` |
| `MINIMO_PERSONAS` | «Meta solo lo da desde 100 personas» | Desgloses demográficos |
| `FALLO_META` | «Meta no la dio» + `detalle` | Un grupo de métricas falló o vino vacío |
| `COMPARTIDA` | «Meta no da cifras de publicaciones compartidas» | FR-023 |
| `PERIODO` | «No disponible para este periodo» | Espectadores de una página en 14 o 30 días (FR-029) |
| `SIN_DATO` | «Meta no da este dato para esta publicación» o «… para esta página» + `detalle` | Meta responde, pero sin el dato, y es su respuesta normal: el «Fatal» 2207086 de `facebook_views` en Instagram cuando no se publicó también en Facebook, o `page_follows_country` vacío (sondeo T008) |
| `SIN_CONFIRMAR` | «No disponible por ahora» + `detalle` | Una cifra cuyo nombre en Meta todavía no se vio en una respuesta real: «Clics en el enlace» de Facebook hasta cerrar V3 (decisión del dueño del 12/10) |

### Desglose

Una lista de partes con su motivo si no hay datos.

| Campo | Tipo |
|---|---|
| `partes` | lista de `{ clave: texto, valor: número }`, de mayor a menor |
| `motivo`, `detalle` | Como en `Cifra`, si no hay partes |

Ejemplos de `clave`: `bio_link_clicked` (acciones en el perfil), `like` (reacciones), `F.25-34`
(edad y sexo), `PE` (país), `seguidores`/`otros`, `organico`/`anuncios`.

### Medio

| Campo | Tipo | Regla |
|---|---|---|
| `tipo` | `IMAGEN` o `VIDEO` | |
| `url` | texto, nulo | Firmada por Meta; caduca. Nula si Meta no la da (derechos de autor) |
| `miniatura` | texto, nulo | Solo videos |

### Aviso de ficha

Una lista de códigos que la ficha explica en una línea cada uno:
`ANTIGUA_SIN_ESTADISTICAS`, `COMPARTIDA`, `SIN_PERMISO_ESTADISTICAS`, `ME_GUSTA_OCULTOS`,
`IMAGEN_NO_DISPONIBLE`, `REEL_SIN_PERMISO_DE_GESTION`. El aviso de «menos de 48 horas» no viene del
servidor: lo calcula la consola (research R10).

### FichaInstagram

| Campo | Tipo |
|---|---|
| `red` | `INSTAGRAM` |
| `id`, `igId`, `usuario` | texto |
| `tipo` | `POST`, `CARRUSEL`, `VIDEO` o `REEL` (los de la 006) |
| `publicadaEn` | instante |
| `enlace` | texto (permalink) |
| `texto` | texto completo; se pinta como texto |
| `medios` | lista de `Medio` (uno, o los del carrusel en orden) |
| `resumen` | `visualizaciones`, `alcance`, `interacciones`, `toquesEnlaceBio`, `seguidores`, `vistasEnFacebook` (`facebook_views`, en fotos, carruseles y reels; con el «Fatal» 2207086, motivo `SIN_DATO`): `Cifra` |
| `interacciones` | `meGusta`, `comentarios`, `compartidos`, `guardados`, `reposts`: `Cifra` |
| `perfil` | `visitas`: `Cifra`; `acciones`: `Desglose`. En reels, motivo `TIPO` sin pedirlos a Meta (da el error 100) |
| `reproduccion` | Solo reels: `tiempoMedio`, `tiempoTotal`, `saltadoEn3s` (porcentaje): `Cifra`. Nulo en los demás |
| `avisos` | lista de avisos |
| `generadoEn`, `copia`, `copiaMotivo` | Como en la 006 |

### FichaFacebook

| Campo | Tipo |
|---|---|
| `red` | `FACEBOOK` |
| `id`, `paginaId`, `paginaNombre` | texto |
| `tipo` | `FOTO`, `VIDEO`, `REEL`, `ENLACE`, `EVENTO`, `TEXTO` u `OTRO`, según el adjunto (research R9). El lector real no da `REEL` hasta ver uno |
| `publicadaEn`, `enlace`, `texto`, `medios` | Como en Instagram |
| `compartida` | booleano |
| `resumen` | `visualizaciones`, `espectadores`, `interacciones`, `clicsEnlace`, `clicsTotal`: `Cifra`. `clicsEnlace` lleva el motivo `SIN_CONFIRMAR` hasta cerrar V3; `clicsTotal` es `post_clicks` |
| `publico` | `seguidoresFrenteAOtros` (`seguidores`/`otros`), `organicoFrenteAAnuncios` (`organico`/`anuncios`): `Desglose` |
| `interacciones` | `reacciones`: `Desglose`; `comentarios`, `compartidos`: `Cifra` (sin `shares`, `compartidos` es 0: V8 y decisión del dueño); `guardados`, `seguidores`: `Cifra` con motivo `RED` |
| `reproduccion` | Solo videos y reels: `tiempoMedio`, `reproducciones3s`, `tiempoTotal`: `Cifra`; `tiempoPorEdadYSexo`, `tiempoPorPais`: `Desglose`. Nulo en los demás |
| `avisos`, `generadoEn`, `copia`, `copiaMotivo` | Como en Instagram |

**`interacciones` del resumen** = reacciones + comentarios + compartidos, solo si están reacciones y
comentarios (los compartidos siempre están: ausentes son 0); si no, `motivo: FALLO_META` y `detalle`
dice cuál falta.

**Espectadores** (`post_total_media_view_unique`) se piden con `period=lifetime` y se toma la entrada
`lifetime`, nunca la `day` (sondeo V13).

### PaginaFacebook

| Campo | Tipo |
|---|---|
| `paginaId` | texto, dígitos |
| `nombre` | texto |
| `foto` | texto, nulo (firmada; caduca) |
| `puedeVerEstadisticas` | booleano, nulo: si la clave tiene la tarea ANALYZE. Meta dio `tasks` en las cinco páginas del sondeo (V11); se deja nulo por si un día no lo da |

`Paginas` = `{ paginas: PaginaFacebook[], faltanFacebook: texto[], generadoEn, copia, copiaMotivo }`.
Con permisos de Facebook que faltan, `paginas` va vacía y `faltanFacebook` dice cuáles.

### PublicacionFacebook (una fila de Contenido)

| Campo | Tipo |
|---|---|
| `id`, `tipo`, `publicadaEn`, `enlace` | Como en la ficha (el mismo mapeo de tipos) |
| `texto` | La primera línea, hasta 120 caracteres, como en la 006 |
| `compartida` | booleano |
| `visualizaciones`, `espectadores`, `reacciones`, `comentarios`, `compartidos`, `clics` | número, nulo. `compartidos` es 0 si Meta no trae `shares`; `clics` es `post_clicks` |

`PublicacionesPagina` = `{ paginaId, publicaciones: PublicacionFacebook[], generadoEn, copia,
copiaMotivo }`. Las 25 últimas; el orden lo hace la consola: por fecha, la más nueva arriba, o por
espectadores si la persona lo elige (FR-035).

### ResumenPagina (historia 4)

| Campo | Tipo |
|---|---|
| `pagina` | `paginaId`, `nombre`, `foto`, `seguidores` (el total de hoy, nulo si Meta no lo da) |
| `periodo` | `dias` (7, 14 o 30), `desde`, `hasta`, como en la 006 |
| `indicadores` | `visualizaciones`, `espectadores`, `interacciones`, `visitas`, `reproducciones3s`, `tiempoVideo`, `clicsAcciones`, `seguidoresGanados`, `seguidoresPerdidos`, `seguidoresNeto`: cada uno `{ actual: Cifra, anterior: Cifra }` |
| `serieVisualizaciones` | lista de `{ fecha: AAAA-MM-DD, valor }` (días de Meta) |
| `serieSeguidores` | lista de `{ fecha, ganados, perdidos }` |
| `reacciones` | `Desglose` por tipo. Los días `{}` no suman; sin reacciones en todo el periodo, `partes` vacía y sin motivo |
| `publico` | `seguidoresFrenteAOtros`, `organicoFrenteAAnuncios`: `Desglose` |
| `seguidoresPorPais` | `Desglose`, los 10 primeros. Si Meta responde vacío, motivo `SIN_DATO` («Meta no da este dato para esta página», decisión del dueño del 12/10) |
| `avisos` | `SIN_PERMISO_ESTADISTICAS` si la página no tiene ANALYZE |
| `generadoEn`, `copia`, `copiaMotivo` | Como en la 006 |

- `espectadores.actual` y `.anterior` solo tienen valor con `dias = 7`; con 14 y 30 llevan el motivo
  `PERIODO` (FR-029; el dueño confirmó el 12/10 que 30 días no usa los 28 de Meta).
- `seguidoresNeto` solo tiene valor si están ganados y perdidos.

### EstadoRedes (cambia, aditivo)

Lo de la 006 (`modo`, `clave`, `venceEn`) más:

| Campo | Tipo |
|---|---|
| `permisos` | lista de texto, nula: los permisos de la clave según `debug_token` |
| `faltanFacebook` | lista de texto: los de Facebook que faltan, por su nombre (FR-020). Vacía si no falta ninguno. Se comprueban `pages_show_list`, `pages_read_engagement`, `read_insights` y `pages_read_user_content` (`PermisosFacebook`, research R5) |

---

## Validaciones de las rutas

| Parámetro | Regla | Si no |
|---|---|---|
| `igId`, `paginaId` | Solo dígitos | 400 |
| `mediaId`, `postId` | `^[A-Za-z0-9_-]{1,80}$` | 400 |
| `postId` | Empieza por `{paginaId}_` (el falso usa el mismo formato) | 404 |
| `igId` / `paginaId` | Está entre las que lee la clave | 404 |
| `owner.id` de la publicación de Instagram | Es el `igId` | 404 |
| `dias` | 7, 14 o 30 | 400 |
| Publicación borrada o ilegible (Meta 100/33) | — | 404 con `codigo: PUBLICACION_NO_EXISTE` |
