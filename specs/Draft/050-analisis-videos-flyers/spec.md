# 050 · Análisis de videos y flyers publicados

Estado: borrador · pedido del 12/12/2026: «vamos con las spec del nuevo módulo de análisis de videos o flyers».

El 14/12/2026 Ricardo respondió qué mide, si entran los anuncios y qué ve la IA: ver «Decisiones» al final. Ese mismo
día aprobó la maqueta y la primera entrega.

## Objetivo

Hoy, para saber si un video rinde más que un flyer, alguien tiene que pedir un análisis aparte. El 12/12/2026 se hizo a
mano: 2,575 consultas a Meta, 1,346 publicaciones leídas y un informe fuera del CRM («¿Por qué no se hacen virales las
publicaciones?»). Ese informe respondió lo que el equipo quería saber, pero es una foto de un solo día.

Este módulo deja ese mismo análisis dentro de la consola y siempre al día. Sirve al dueño y a quien lleva las redes de
cada marca para ver, sin pedirle nada a nadie:

- qué formato llega más lejos en cada cuenta (video contra flyer);
- qué publicaciones funcionaron, cuáles no y en qué se diferencian;
- con qué ritmo se publica y cuántos días lleva cada cuenta en silencio;
- qué señales faltan: compartidos, guardados, comentarios y retención.

## Contexto

Rutas Java relativas a `src/main/java/com/renaser/crm/renaser_crm/redes/`. Comprobado en `origin/main` (095b5796) el
14/12/2026.

- **Qué hay hoy.** La sección «Redes sociales» (specs 006, 007 y 008) lee Instagram y Facebook con la clave de Meta del
  equipo, y TikTok con su propia conexión. Trabaja con una cuenta elegida: muestra su resumen de 7, 14 o 30 días y sus
  últimas publicaciones, con la ficha de cada una.
- **Por qué no alcanza.**
  - De Instagram y de Facebook se leen solo las últimas 25 publicaciones de cada cuenta, sin pasar de página
    (`infraestructura/LectorInstagramMeta.java:295` y `infraestructura/LectorFacebookMeta.java:83`).
  - Se guarda solo la última lectura (`redes_copia`, V20, y `redes_copia_detalle`, V26): cada respuesta buena pisa la
    anterior. No hay historial.
  - Meta se lee solo cuando alguien abre la pantalla, con 10 minutos de vigencia (`aplicacion/CacheRedes.java`). No hay
    lectura programada.
  - No hay una vista que compare cuentas entre sí. Por formato solo existe el alcance sumado de una cuenta, sin
    medianas ni mejores y peores.
- **Qué ya existe y se reutiliza.**
  - El cliente de Meta, que solo hace consultas de lectura y reintenta cuando Meta limita
    (`infraestructura/ClienteGraphMeta.java`).
  - La regla «lo que Meta no dio no es un 0»: cada cifra lleva un valor o un motivo (`aplicacion/FichaPublicacion.java`,
    `Cifra` y `Motivo`).
  - La foto diaria de TikTok (`aplicacion/FotoDiariaTiktok.java`, V33): una fila por cuenta y por video cada día. Es el
    patrón para el historial de Instagram y Facebook.
  - La ficha de cada publicación y el aviso de la clave de Meta.
  - Los gráficos propios de la consola (`crm-ui/src/app/shared/graficos/`): no hay librería de gráficos.
  - La marca de cada cuenta, que ya se asigna en «Cuentas de Meta» (`red_cuenta.marca_id`, V58). El módulo de redes
    todavía no la usa.
  - Los lectores falsos de las pruebas. Hoy traen 2 cuentas de Instagram y 2 páginas de Facebook, con 12 y 3
    publicaciones: hay que ampliarlos a 12 meses.
- **«Flyer» no es un tipo de Meta.** Una imagen llega como post, foto o carrusel.
- **Qué enseñó el análisis del 12/12** (se adopta como regla de esta spec):
  - Las cifras de los reels anteriores a 2025 no son fiables en Meta (por ejemplo, 4,465 vistas con un alcance de 2).
    Por eso se trabaja con los últimos 12 meses.
  - Unas 14 publicaciones antiguas devuelven error al pedir sus cifras. Eso no es un cero.
  - Meta da la demografía solo a cuentas con 100 seguidores o más.
  - Meta no separa seguidores de no seguidores por publicación, solo por cuenta.
  - Leer todo costó 2,575 llamadas, el 2 % de la cuota.
- **Qué cuentas lee la clave hoy:** 5 de Instagram y 5 páginas de Facebook.
- **Dónde vive la clave.** Solo en producción. En local y en las pruebas, Meta es falso (datos de ensayo).
- **Referencias:** `specs/Draft/006-redes-sociales`, `specs/Draft/007-redes-tiktok`,
  `specs/Draft/008-fichas-publicacion`, `specs/Draft/008-embudo-flyers-externos`.

## Glosario

- **Video:** en Instagram, un reel. En Facebook, una publicación de video.
- **Flyer:** en Instagram, una imagen o un carrusel. En Facebook, una foto. (Ver la decisión D-03.)
- **Mediana:** el valor del medio. Se usa en lugar del promedio para que un solo video muy visto no mueva la cifra.
- **Interés:** de cada 100 personas que vieron la publicación, cuántas la guardaron, la compartieron o la comentaron. Es la suma de
  esas tres cifras ÷ personas alcanzadas × 100. Facebook no da los guardados: ahí se usan compartidos y comentarios, y la pantalla
  lo dice. Es la cifra que decide si una publicación funcionó (D-07).
- **Veces lo normal:** interés de la publicación ÷ mediana del interés de su mismo formato y su misma cuenta en el periodo.
- **Múltiplo:** vistas de un reel ÷ mediana de vistas de los reels de su misma cuenta en el periodo. Un reel con 2.0×
  tuvo el doble de lo normal en esa cuenta.
- **Salida a 3 segundos:** porcentaje de personas que deja el reel antes de los 3 segundos.
- **Compartidos por cada 100 alcanzados:** compartidos ÷ personas alcanzadas × 100, calculado sobre las sumas.
- **Días sin publicar:** días desde la última publicación de la cuenta.

## Alcance

**Incluye**

1. **Tablero** por cuenta de Instagram y por página de Facebook.
2. **Video contra flyer:** alcance por formato.
3. **Mejores y peores** publicaciones de cada cuenta, videos y flyers, según el interés.
4. **Ritmo** de publicación.
5. **Público:** de dónde son y quiénes son los seguidores, y cuántos se ganan y se pierden.
6. **Pagado frente a orgánico:** cuánto del alcance viene de anuncios.
7. **Calidad del texto:** hashtags de más, marcas de borrador publicadas y largo.
8. **El porqué, con IA:** qué tienen en común las mejores y las más flojas, y qué repetir.
9. La lectura de **todas** las publicaciones de los últimos 12 meses, guardada en el CRM y actualizada cada día.

Los puntos 5, 6 y 7 quedan para una entrega posterior (D-02): sus requisitos (FR-025, FR-026 y FR-027) y los criterios AC-07 y
AC-08 no se construyen en esta.

**Queda fuera**

- Publicar, responder o cambiar algo en las redes. El CRM solo lee.
- Los anuncios pagados uno por uno, con su gasto y su costo por resultado: van en la segunda entrega (D-08).
- Evaluar una pieza antes de publicarla.
- Que la IA vea el contenido del video: solo ve su portada.
- Higgsfield: no se usa.
- TikTok: no da alcance ni tiempo visto, así que no se puede comparar con las otras dos redes. Iría en otra spec.
- Saber cuántas inscripciones trajo cada flyer. Para eso hay que unir el flyer del CRM con su publicación (spec
  `008-embudo-flyers-externos`).
- El puntaje del perfil (bio, enlace, destacadas) y el mejor día y hora: el análisis del 12/12 no encontró un patrón
  fiable de día y hora.
- Analizar publicaciones de otras cuentas (competidores o referencias).
- Exportar a PDF o a Excel.
- Cambios en lo que hoy muestra «Redes sociales»: sus pestañas quedan igual.

## Comportamiento esperado

1. La persona abre «Análisis de contenido» en la consola (ubicación: decisión D-01).
2. Ve el tablero con todas las cuentas, separado en Instagram y Facebook, y arriba la fecha y la hora de la última
   lectura.
3. Elige el periodo (12 meses, 90 días o 30 días) y, si quiere, una marca.
4. Toca una cuenta y ve su detalle: video contra flyer, mejores y peores, ritmo, público, pagado frente a orgánico y
   calidad del texto.
5. Toca una publicación y se abre su ficha, la misma que ya existe en «Redes sociales».
6. El CRM vuelve a leer Meta solo, una vez al día. La persona también puede tocar «Actualizar ahora».
7. Si Meta falla o limita las consultas, la pantalla sigue mostrando la última lectura completa y avisa qué pasó.

## Requisitos

### Acceso

- **FR-001.** La consola tiene la entrada «Análisis de contenido» (ubicación: D-01). Entra el mismo equipo que hoy usa
  la consola, sin roles nuevos.
- **FR-002.** La pantalla sigue el diseño de la consola: tema claro y oscuro, y los componentes que ya usa «Redes
  sociales».
- **FR-003.** El módulo va detrás de un interruptor, apagado por defecto. Apagado, la entrada no aparece y el CRM no
  hace ninguna consulta nueva a Meta.

### Lectura y guardado

- **FR-004.** El CRM lee de cada cuenta de Instagram y de cada página de Facebook **todas** las publicaciones de los
  últimos 12 meses con sus cifras, no solo las últimas 25.
- **FR-005.** El CRM solo lee de Meta. La clave de Meta nunca llega al navegador.
- **FR-006.** Lo leído se guarda en el CRM. La pantalla se arma con lo guardado: abrirla no dispara consultas a Meta.
- **FR-007.** La lectura se repite sola una vez al día. «Actualizar ahora» la lanza a pedido. Nunca corren dos lecturas
  a la vez.
- **FR-008.** La pantalla muestra «Actualizado: <fecha y hora>» con la última lectura completa.
- **FR-009.** Una lectura que falla a medias no reemplaza a la anterior: se sigue mostrando la última completa, con un
  aviso que dice qué cuenta falló y por qué.
- **FR-010.** Cada lectura diaria queda guardada con su fecha: los seguidores de cada cuenta y las cifras de cada
  publicación. Así hay historial desde el día en que se enciende el módulo. Hacia atrás no hay historial de seguidores.
- **FR-011.** Si Meta avisa que la cuota está por agotarse, la lectura se detiene y continúa en la siguiente pasada.

### Reglas de cálculo

- **FR-012.** Ningún número se inventa. Lo que Meta no entrega se muestra como «No disponible», con su motivo, y no
  entra en sumas ni en medianas. Nunca cuenta como cero.
- **FR-013.** Al lado de cada mediana se muestra con cuántas publicaciones se calculó (por ejemplo, «19 reels»). Con
  menos de 5 publicaciones, la cifra lleva la marca «muestra chica».
- **FR-014.** Las tasas se calculan sobre sumas (suma de compartidos ÷ suma de alcanzados), no como promedio de las
  tasas de cada publicación.
- **FR-015.** Instagram y Facebook nunca se suman en un mismo total. En Instagram la cifra se llama «alcance» y en
  Facebook «espectadores».
- **FR-016.** Los números y las fechas van en formato de Perú y en la hora de Lima.
- **FR-017.** Una publicación con menos de 3 días lleva la marca «reciente» y no entra en mejores y peores, porque sus
  cifras todavía crecen.

### Tablero

- **FR-018.** Una fila por cuenta de Instagram con: seguidores, publicaciones del periodo, mediana de vistas por reel,
  el mejor reel (con enlace), salida a 3 segundos (mediana), segundos vistos por reel, comentarios, compartidos,
  guardados, compartidos por cada 100 alcanzados y días sin publicar.
- **FR-019.** Una fila por página de Facebook con: seguidores, publicaciones del periodo, espectadores por video
  (mediana), espectadores por foto (mediana), reacciones, comentarios, compartidos y días sin publicar.
- **FR-020.** El tablero se puede ordenar por cualquier columna y filtrar por marca.

### Detalle de una cuenta

- **FR-021. Video contra flyer.** Personas alcanzadas por publicación (mediana) en cada formato: reel, imagen y
  carrusel en Instagram; video y foto en Facebook. Cuando los dos formatos tienen datos, dice cuántas veces más lejos
  llega uno que el otro.
- **FR-022. Mejores y peores.** Por formato, las 3 publicaciones con más interés y las 3 con menos, con: interés, veces lo normal,
  fecha, personas alcanzadas, guardados, compartidos, comentarios y la primera línea del texto; en los reels, además, el múltiplo
  de vistas, la salida a 3 segundos y los segundos vistos. Se puede ver la lista completa y ordenarla por otra columna. Por
  defecto se ordena por interés, nunca por vistas. Una publicación vista por menos de 100 personas no entra: con tan poca gente,
  un solo guardado mueve la cifra.
- **FR-023. Ritmo.** Publicaciones por semana y por mes, por formato; el hueco más largo del periodo; los días sin
  publicar, y el día con más publicaciones.
- **FR-024. Evolución.** La mediana de vistas por reel de cada mes del periodo, con la cantidad de reels de cada mes.
  Un mes sin reels dice «sin reels», no cero.
- **FR-025. Público.** Seguidores por país, edad y género, y seguidores ganados y perdidos. Si la cuenta tiene menos de
  100 seguidores, dice «Meta no da este dato a cuentas con menos de 100 seguidores».
- **FR-026. Pagado frente a orgánico.** En Instagram, alcance de los últimos 30 días separado en anuncios y sin pauta,
  y este último por formato.
- **FR-027. Calidad del texto.** Por reglas fijas, sin IA: porcentaje de textos con más de 5 hashtags, publicaciones con
  asteriscos de formato a la vista (`**texto**`) y largo del texto (mediana). Cada aviso lista sus publicaciones.
- **FR-028. Valores de referencia** (decisión D-05). Salida a 3 segundos: menos de 50 % está bien y más de 70 % está
  mal. Compartidos: 1 o más por cada 100 alcanzados está bien. La pantalla dice que son una referencia gruesa.

### El porqué, con IA

- **FR-031.** En el detalle de una cuenta, el botón «Explicar por qué» pide el análisis. Corre en segundo plano con la suscripción
  de ChatGPT que ya usan los reportes (spec 028), una a la vez. Nunca usa una clave pagada: si la suscripción falla, no hay respaldo
  y la pantalla dice el motivo.
- **FR-032.** La IA recibe solo las mejores y las más flojas de esa cuenta: su texto, sus cifras ya calculadas y su imagen (el
  flyer, la primera imagen del carrusel o la portada del reel). Nunca recibe la clave de Meta ni datos de personas.
- **FR-033.** Devuelve qué tienen en común las mejores, qué tienen en común las más flojas y hasta 3 acciones. Cada punto dice en
  qué publicaciones se apoya. Lo que no sale de las cifras va rotulado como suposición.
- **FR-034.** El Validador que ya existe bloquea el texto si trae un número que el CRM no calculó, un teléfono o un correo. Un
  texto bloqueado no se muestra.
- **FR-035.** Pedirlo otra vez con las mismas cifras devuelve el análisis guardado, con su fecha. «Volver a generar» hace uno nuevo.
- **FR-036.** Si una imagen no se puede leer, el análisis sale solo con texto y cifras, y lo dice.
  Si la IA falla, todo lo demás de la pantalla sigue igual.
- **FR-037.** Para pedir el análisis de un formato hacen falta 8 publicaciones comparables (3 días publicadas y 100 personas
  alcanzadas) y que alguna tenga interés; si no, la pantalla dice cuál de las dos falta. Una publicación que nadie guardó, compartió
  ni comentó nunca sale entre las mejores. (Ajustado el 14/12/2026 con las cuentas reales.)
- **FR-038.** El texto de la IA nombra las publicaciones por su título, nunca por su referencia interna (P1, P2…).

### Avisos

- **FR-029.** La pantalla avisa si la clave de Meta falta, no es válida o es temporal, igual que «Redes sociales».
- **FR-030.** Si a la clave le falta un permiso para una cifra, esa cifra dice «No disponible» con el permiso que falta.

## Referencia visual

- Maqueta: <https://claude.ai/artifact/FcF5DzZb6jBf95Srut81ia> (con datos de ejemplo). Aprobada por Ricardo el
  14/12/2026.
- Punto de partida: el informe del 12/12/2026 (<https://claude.ai/artifact/6TyrtM32mvVVxNWR84kNwc>), que ya muestra
  el tablero, las barras por mes, video contra flyer y la tabla de mejores y peores.
- Diseño existente: la sección «Redes sociales» de la consola (`crm-ui/src/app/features/redes/`).
- Pantallas y estados: tablero con datos; detalle de una cuenta; sin datos todavía (primera lectura en curso); lectura
  fallida con la copia anterior; cuenta con menos de 100 seguidores; módulo apagado.
- Escritorio y móvil: 1440 × 900 y 390 × 844. En móvil las tablas se desplazan de lado.

## Criterios de aceptación

Todos se comprueban con el Meta falso de las pruebas, que trae cuentas con reels, imágenes y carruseles de 12 meses.

- **AC-01.** Dada una cuenta de Instagram con 40 publicaciones en 12 meses, cuando se abre el tablero, entonces su fila
  cuenta las 40, no 25.
- **AC-02.** Dada una cuenta con reels de 100, 200 y 900 vistas, cuando se abre el tablero, entonces la mediana de
  vistas por reel dice 200 y al lado «3 reels», con la marca «muestra chica».
- **AC-03.** Dada una publicación a la que Meta no le da alcance, cuando se abre el detalle, entonces esa cifra dice «No
  disponible» con su motivo y la mediana se calcula sin esa publicación.
- **AC-04.** Dada una cuenta con reels de alcance mediano 150 e imágenes de alcance mediano 10, cuando se abre «Video
  contra flyer», entonces dice que el video llega 15 veces más lejos.
- **AC-05.** Dado un flyer con 200 personas alcanzadas, 6 guardados, 3 compartidos y 1 comentario, y una mediana de interés de 2 en
  los flyers de su cuenta, cuando se abre «Mejores y peores», entonces dice interés 5 y «2.5 veces lo normal».
- **AC-06.** Dada una cuenta cuya última publicación fue hace 44 días, cuando se abre el tablero, entonces dice «44
  días» sin publicar.
- **AC-07.** Dada una cuenta con 80 seguidores, cuando se abre «Público», entonces dice «Meta no da este dato a cuentas
  con menos de 100 seguidores» y no muestra gráficos vacíos.
- **AC-08.** Dado un texto con 12 hashtags y otro con `**negritas**`, cuando se abre «Calidad del texto», entonces los
  dos aparecen en su aviso, con enlace a la publicación.
- **AC-09.** Dada una lectura que falla en una cuenta, cuando se abre la pantalla, entonces se ven los datos de la
  lectura anterior, la fecha de esa lectura y el aviso con la cuenta que falló.
- **AC-10.** Dado el módulo apagado, cuando se abre la consola, entonces no aparece la entrada y el CRM no consulta a
  Meta por este módulo.
- **AC-11.** Dadas dos lecturas en días distintos, cuando se consulta una publicación, entonces el CRM tiene sus cifras
  de los dos días.
- **AC-12.** Dado el tablero abierto en 1440 × 900 y en 390 × 844, cuando se compara con la maqueta aprobada, entonces
  las columnas, el orden de los bloques y los avisos coinciden.
- **AC-13.** Las pestañas de «Redes sociales» muestran lo mismo que antes de este cambio.

- **AC-14.** Dado un análisis de la IA con un número que no está en las cifras, cuando termina, entonces queda bloqueado y la
  pantalla dice que no se pudo generar, sin mostrar el texto.
- **AC-15.** Dada una cuenta con 7 flyers, cuando se abre su detalle, entonces el análisis de flyers no se puede pedir y dice por qué;
  con 8, sí.
- **AC-16.** Dada una portada que ya no se puede descargar, cuando se pide el análisis, entonces sale con texto y cifras y avisa que
  no vio la imagen.

## Casos límite y errores

- **Cuenta sin publicaciones en el periodo:** su fila dice «sin publicaciones» y los días sin publicar. El detalle no
  muestra gráficos vacíos.
- **Un formato sin datos** (por ejemplo, una cuenta que solo publica reels): «Video contra flyer» muestra el formato
  que hay y dice que no hay con qué comparar.
- **Mes sin reels:** «sin reels», no cero.
- **Publicaciones antiguas con error de Meta:** «No disponible», fuera de los cálculos.
- **Clave vencida o sin permiso:** aviso, y se conserva la última lectura.
- **Meta limita las consultas a mitad de la lectura:** se detiene, no reemplaza la copia anterior y sigue en la próxima
  pasada.
- **«Actualizar ahora» dos veces seguidas:** corre una sola lectura; la segunda dice que ya hay una en curso.
- **Publicación que ya no existe en la red:** se queda con sus últimas cifras guardadas y la marca «ya no está en la
  red».
- **Cuenta sin marca asignada:** aparece en el tablero, en el grupo «Sin marca».
- **Primera vez, sin ninguna lectura:** la pantalla dice que la primera lectura está en curso y cuánto falta.

## Datos y compatibilidad

- **Se guarda:** cada publicación de los últimos 12 meses (red, cuenta, formato, fecha, texto, enlace), sus cifras por
  día de lectura y los seguidores de cada cuenta por día de lectura.
- **Registros existentes:** no cambia lo que ya guarda «Redes sociales». Las tablas de hoy quedan igual.
- **Migraciones:** una migración nueva del CRM (la siguiente libre es la V79). Ninguna migración publicada se edita.
- **Marca:** sale de la cuenta registrada en «Cuentas de Meta». Una cuenta que la clave lee y no está registrada ahí va
  en «Sin marca».
- **Sin cambios** en el bot, en la landing ni en postulantes.

## Verificación

- **Actor y datos:** una persona con sesión en la consola. Meta falso con, al menos, 3 cuentas de Instagram y 2 páginas
  de Facebook que cubran: cuenta grande, cuenta con menos de 100 seguidores, cuenta sin publicaciones, publicación sin
  alcance y texto con hashtags de más.
- **E2E repetibles (Playwright, sin ventana):** una prueba de pantalla nueva que recorra el tablero, el detalle de una
  cuenta, «Actualizar ahora», la lectura fallida y el módulo apagado. Hoy ninguna prueba de pantalla recorre las
  cifras de Instagram y Facebook: las dos de redes cubren las automatizaciones.
- **Pruebas de cálculo:** mediana, múltiplo, tasas sobre sumas, datos ausentes y muestra chica.
- **Evento de pago y gratuito:** este módulo no toca eventos, inscripciones ni pagos. Sus E2E actuales deben seguir en
  verde.
- **Con Chrome visible:** tablas anchas en móvil, textos largos en la primera línea y tema oscuro.
- **Comparación visual:** tablero y detalle en las dos medidas, contra la maqueta aprobada.
- **Lo que el dueño comprueba en persona:** con la clave real (pide su permiso cada vez), que las cifras de 12 meses de
  una cuenta coincidan con las del informe del 12/12/2026.

## Supuestos

Los tomé para no frenar la spec. Si alguno no va, se cambia.

- S-01. Instagram y Facebook entran. TikTok queda para otra spec.
- S-02. El periodo por defecto es 12 meses, con las opciones de 90 y 30 días.
- S-03. La lectura automática es una vez al día.
- S-04. «Muestra chica» es menos de 5 publicaciones y «reciente» es menos de 3 días.
- S-05. El historial diario se guarda sin fecha de borrado.

## Decisiones

Tomadas por Ricardo el 14/12/2026:

- **D-04. IA.** Sí, y ve el texto, las cifras y la imagen.
- **D-06. Hasta dónde llega.** Se sigue con el arnés hasta abrir el PR. Fusiona Ricardo.
- **D-07. Qué es «funcionó».** El interés de la gente: guardados, compartidos y comentarios según cuánta gente lo vio.
- **D-08. Anuncios.** En un segundo PR, con gasto y costo por resultado.

Tomadas con la opción recomendada; si una no va, se cambia:

- **D-03. Qué cuenta como flyer.** Toda imagen o carrusel.
- **D-05. Valores de referencia.** Los del informe del 12/12/2026.

Aprobadas por Ricardo con la maqueta, el 14/12/2026:

- **D-01. Dónde va en la consola.** Entrada propia «Análisis de contenido», junto a «Redes sociales».
- **D-02. Qué entra en la primera entrega.** El núcleo con la IA: tablero, video contra flyer, mejores y peores, ritmo y el porqué.
  Público, pagado frente a orgánico y calidad del texto quedan para después.
