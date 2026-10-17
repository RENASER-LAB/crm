# Feature Specification: Ficha de cada publicación en Redes sociales

Estado: borrador

**Feature Branch**: `008-fichas-publicacion`

**Created**: 2026-10-12

**Status**: Draft

**Input**: User description: en «Redes sociales» del CRM, poder ver las estadísticas de cada
publicación, como en la ficha de una publicación de Meta Business Suite (Andy, 12/10/2026).

El dueño enseñó la ficha de Business Suite de una publicación de Facebook de la página «Klein
Merma», publicada por Renaser Lab. Esa ficha tiene:

- **un resumen**: Visualizaciones, Espectadores, Interacciones, Clics en el enlace y Seguidores;
- **una gráfica** de las visualizaciones acumuladas desde que se publicó (15 min, 4 h, 9 h, 16 h,
  1 d 6 h…), comparada con las «visualizaciones típicas de tus publicaciones»;
- **cuatro pestañas**: Total, Público, Edad y sexo, y Principales países;
- **las interacciones** desglosadas: Me gusta y reacciones, Comentarios, Veces que se compartió y
  Veces que se guardó;
- **los clics en el enlace**;
- **una vista previa** como en el feed, con el texto, las imágenes y «Ver publicación en Facebook».

Esta spec amplía la 006 (`specs/Draft/006-redes-sociales`): lleva esa ficha a la pestaña Contenido, con
lo que Meta entrega hoy para cada publicación, y suma las páginas de Facebook, que el CRM todavía no
lee. Lo que Business Suite enseña y Meta no entrega por su API queda fuera, dicho con claridad.

## Clarifications

### Session 2026-10-12

Petición del dueño, con dos decisiones.

- Q: ¿De qué redes? → A: De Instagram, que ya está conectado en el CRM con la clave de Meta del
  equipo, **y** de las páginas de Facebook, que hoy el CRM no lee.
- Q: ¿Dónde se abre la ficha? → A: Como un **panel a la derecha** al tocar una publicación en la
  pestaña Contenido, sin salir de la lista.
- Consecuencia: tocar una publicación en Contenido ya no abre Instagram en otra pestaña, como dice
  hoy la 006 (historia 2, escenario 3). Abre la ficha, y la ficha lleva el enlace a la red.

Segunda ronda con el dueño, tras investigar lo que da la API de Meta:

- Q: ¿Se pide `pages_manage_engagement` para las cifras de los reels de Facebook? → A: **No**. La
  clave se queda de solo lectura; los reels de Facebook enseñan lo que dan los demás permisos.
- Q: Meta no da la curva de las primeras horas ni las «visualizaciones típicas». ¿Qué se hace? →
  A: **Queda fuera**. La ficha enseña los totales de toda la vida; ni curva propia ni mediana.
- Q: Con una página de Facebook elegida, ¿qué hace Resumen? → A: ~~**Dice que todavía no está y
  lleva a Contenido** (FR-019). El resumen de páginas queda para otra spec.~~ **Sustituida por la
  tercera ronda**: el Resumen de las páginas entra en esta spec.
- Q: ¿Cómo se elige la cuenta? → A: **Un solo selector** con las cuentas de Instagram y las páginas
  de Facebook, agrupadas por red (FR-017).

Tercera ronda con el dueño (12/10/2026), durante el plan:

- Q: ¿Se suma el Resumen de las páginas de Facebook? → A: **Sí, en esta spec** (cambia la decisión
  anterior de la segunda ronda). Con una página elegida, la pestaña Resumen enseña las estadísticas
  de la página en el periodo, como el Resumen de Instagram de la 006, hasta donde la API de Meta lo
  da (historia 4, FR-019 y FR-027 a FR-034). Lo que Business Suite enseña y la API no da sale «No
  disponible», nunca inventado. Los permisos no cambian: `read_insights`, `pages_read_engagement` y
  la tarea «Estadísticas» (ANALYZE) en cada página lo cubren.

Cuarta ronda con el dueño (12/10/2026), al cerrar el sondeo con la clave real (T008):

- Q: Ninguna publicación de las páginas probadas tenía un enlace, así que no se vio cómo llama Meta a
  los «clics en el enlace». ¿Qué enseña la ficha de Facebook? → A: **Los «Clics» totales**
  (`post_clicks`). «Clics en el enlace» sale **«No disponible»** hasta que una respuesta real con una
  publicación con enlace confirme el nombre del tipo. No se da por supuesto `link clicks`.
- Q: Meta no trae `shares` en las publicaciones que nadie compartió. ¿Se enseña 0 o «No
  disponible»? → A: **0**. En 102 publicaciones nunca llegó un `shares.count` de 0: solo 1, 2, 3, 5
  y 9. Que falte quiere decir que nadie la compartió.
- Q: Meta responde vacío a los seguidores por país de la página. ¿Se quita? → A: **Se queda.** Si
  Meta lo da vacío, sale «Meta no da este dato para esta página», con el motivo, nunca un valor
  inventado.
- Q: Preguntas del plan: ¿migración para guardar las copias? → A: **Sí** (V28, número provisional).
  ¿Espectadores de la página en 30 días con los 28 de Meta? → A: **No**: «No disponible para este
  periodo».
- Q: El sondeo vio publicaciones de Facebook que son eventos, y fotos de portada o de perfil. ¿Cómo
  se llaman en pantalla? → A: **«Evento»** (`EVENTO`) y **«Otra»** (`OTRO`).
- Q: Instagram también da «Visualizaciones en Facebook» (`facebook_views`) en las fotos y los
  carruseles que se publicaron a la vez en Facebook. ¿Se enseña también ahí, y no solo en los reels?
  → A: **Sí**, en fotos, carruseles y reels. Si no se publicó en Facebook, Meta responde con el error
  «Fatal» 2207086 y la cifra sale «No disponible» (motivo `SIN_DATO`).

### Session 2026-10-13

Quinta ronda con el dueño (13/10/2026), en la revisión visual (T052):

- Q: ¿En qué orden van las publicaciones de Contenido de las cuentas de Meta? → A: **Por fecha, la
  más nueva arriba**, en Instagram y en Facebook. Sustituye el orden por alcance de la 006 (historia
  2, escenario 1) y el orden por espectadores de FR-018. Los títulos lo dicen: «Publicaciones más
  recientes».
- Q: ¿Se puede seguir ordenando por la cifra principal? → A: **Sí**, con dos botones junto al
  título: «Más recientes» (por defecto) y «Más alcance» en Instagram o «Más espectadores» en
  Facebook. La elección se recuerda en ese navegador, aparte para cada red (FR-035).
- Q: ¿Y con la ficha abierta al lado? → A: La lista compacta sigue con el texto, su tipo y su fecha
  debajo, y una sola cifra: el alcance o los espectadores, con cualquier orden.

## Glosario

- **Ficha**: el panel con las estadísticas y la vista previa de una sola publicación.
- **Red**: Instagram o Facebook.
- **Cuenta**: una cuenta profesional de Instagram que la clave del equipo puede leer (como en la
  006).
- **Página**: una página de Facebook que la clave del equipo puede leer, por ejemplo Klein Merma.
- **Publicación**: una pieza ya publicada por la cuenta o por la página. En Instagram: post de
  imagen, carrusel, video o reel. En Facebook: foto, video, reel, enlace o texto.
- **Visualizaciones**: las veces que se vio o se reprodujo la publicación. Cuenta las repeticiones.
- **Alcance** (Instagram) y **Espectadores** (Facebook): las cuentas o personas distintas que la
  vieron al menos una vez. Meta los mide de forma parecida, pero no idéntica, y por eso la ficha
  usa el nombre de cada red.
- **Interacciones**: lo que la gente hizo con la publicación. En Instagram, el total que da Meta
  (me gusta, comentarios, guardados y compartidos, menos los que se deshicieron). En Facebook, la
  suma de reacciones, comentarios y compartidos, porque Meta no da un total.
- **No disponible**: Meta no entrega ese dato para esa publicación. Siempre va con el motivo: el
  tipo de publicación, su antigüedad, un permiso que falta, un mínimo de personas, un fallo de Meta,
  que Meta responde sin ese dato para esa publicación o página, o que su nombre en Meta todavía no
  está confirmado. Nunca se enseña como 0.
- **Permisos de la clave**: lo que la clave de Meta del equipo tiene permitido leer.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Ver la ficha de una publicación de Instagram (Priority: P1)

En la pestaña Contenido, la persona toca una publicación de Instagram. A la derecha se abre su
ficha y la lista sigue a la vista. La ficha tiene:

- **la cabecera**: el formato, la fecha y la hora de publicación y la cuenta;
- **el resumen**: visualizaciones, alcance, interacciones, toques en el enlace de la bio después de
  verla y seguidores ganados con ella;
- **las interacciones** desglosadas: me gusta, comentarios, compartidos, guardados y reposts;
- **el perfil**: las visitas al perfil y lo que la gente hizo en él después de verla (tocar el
  enlace de la bio, llamar, escribir un correo, pedir cómo llegar, mandar un mensaje u otras);
- **la reproducción**, solo en los reels: el tiempo medio de visualización, el tiempo total
  reproducido, el porcentaje de personas que lo saltaron en los 3 primeros segundos y las
  visualizaciones en Facebook si se compartió allí;
- **la vista previa**: el texto completo, la imagen o la miniatura del video (o las imágenes del
  carrusel) y «Ver publicación en Instagram».

Lo que Meta no da para ese tipo sale como «No disponible para este tipo». Por ejemplo, Meta no da
las visitas al perfil ni los seguidores ganados con un reel.

**Why this priority**: Instagram ya está conectado y la clave ya tiene los permisos. Es la ficha que
el equipo puede usar ya, sin pasos en Meta.

**Independent Test**: con la clave real, abrir Contenido en renaser.consulting, tocar un post, un
carrusel y un reel, y comparar cada cifra de la ficha con la que enseña Meta para esa publicación.
En el reel, comprobar que las visitas al perfil y los seguidores dicen «No disponible para este
tipo».

**Acceptance Scenarios**:

1. **Given** la pestaña Contenido de una cuenta, **When** la persona toca una publicación, **Then**
   se abre su ficha a la derecha, la lista sigue visible con la fila marcada y no se pierde el
   desplazamiento de la lista.
2. **Given** una ficha abierta, **When** la persona toca otra publicación de la lista, **Then** la
   ficha cambia a esa publicación sin cerrarse.
3. **Given** una ficha abierta, **When** la persona pulsa cerrar o la tecla Escape, **Then** el
   panel se cierra y el foco vuelve a la fila de la publicación.
4. **Given** un post de imagen o un carrusel, **When** se abre su ficha, **Then** se ven el
   resumen, las interacciones, el perfil y la vista previa, y no se ve la parte de reproducción.
5. **Given** un reel, **When** se abre su ficha, **Then** se ve la reproducción, y los toques en el
   enlace de la bio, los seguidores ganados y el perfil dicen «No disponible para este tipo».
6. **Given** un carrusel, **When** se abre su ficha, **Then** la vista previa deja pasar sus
   imágenes una a una, y las cifras son las del carrusel entero.
7. **Given** una ficha abierta, **When** la persona pulsa «Actualizar» en la ficha, **Then** las
   cifras son las de Meta en ese momento, y la ficha dice a qué hora se leyeron.
8. **Given** una publicación de hace menos de 48 horas, **When** se abre su ficha, **Then** un aviso
   dice que Meta puede tardar hasta 48 horas en completar las cifras.

---

### User Story 2 - Conectar las páginas de Facebook y ver su contenido (Priority: P2)

El dueño añade en Meta los permisos de Facebook a la clave del equipo (ver «Qué tiene que hacer el
dueño en Meta»). Desde ese momento, el selector de la sección enseña, además de las cuentas de
Instagram, las páginas de Facebook que la clave puede leer, cada una con su nombre y su foto, y
agrupadas por red.

Con una página elegida, la pestaña Contenido enseña sus últimas 25 publicaciones, de la más nueva a
la más antigua, o de más a menos espectadores si la persona lo elige (quinta ronda, 13/10). Cada
una lleva su tipo, su fecha, sus visualizaciones, sus espectadores, sus reacciones, sus comentarios,
sus compartidos y sus clics. Igual que en Instagram, una marca señala
las publicadas dentro del periodo.

**Why this priority**: sin las páginas no hay ficha de Facebook. Pero exige un paso del dueño en
Meta, y por eso va después de Instagram.

**Independent Test**: con la clave con los permisos nuevos, elegir la página Klein Merma, abrir
Contenido y comprobar que salen sus últimas publicaciones, la más nueva arriba, que «Más
espectadores» las ordena por espectadores, y que llevan las cifras que da Meta. Con una clave sin
esos permisos, comprobar que la sección dice cuáles faltan.

**Acceptance Scenarios**:

1. **Given** una clave con los permisos de Facebook, **When** la persona abre el selector, **Then**
   ve dos grupos, «Instagram» y «Facebook», con las cuentas y las páginas que la clave lee.
2. **Given** una página elegida, **When** se abre Contenido, **Then** se ven hasta 25 publicaciones
   de la página, de la más nueva a la más antigua, y lo que Meta no dio sale «—». Con «Más
   espectadores», van de más a menos espectadores y las que no tienen cifras van al final.
   ~~Antes: de más a menos espectadores~~ (sustituido el 13/10, quinta ronda).
3. **Given** una clave sin alguno de los permisos de Facebook, **When** se abre la sección, **Then**
   un aviso dice qué permisos faltan, por su nombre, y que el dueño los añade en Meta. Instagram
   sigue funcionando igual.
4. **Given** una página elegida, **When** la persona abre la pestaña Resumen, **Then** ve el resumen
   de la página (historia 4). ~~Antes: la pantalla decía que el resumen de páginas todavía no estaba
   y llevaba a Contenido~~ (sustituido el 12/10, tercera ronda).
5. **Given** que la persona eligió una página, **When** vuelve a abrir la sección otro día, **Then**
   se abre esa página, como pasa hoy con la cuenta.

---

### User Story 3 - Ver la ficha de una publicación de Facebook (Priority: P3)

Con una página elegida, la persona toca una publicación en Contenido y se abre su ficha a la
derecha, como en Instagram. La ficha tiene:

- **el resumen**: visualizaciones, espectadores, interacciones, clics en el enlace y clics en
  total;
- **el público**: cuántas visualizaciones vinieron de seguidores de la página y cuántas de otras
  personas, y cuántas fueron orgánicas y cuántas de anuncios;
- **las interacciones** desglosadas: las reacciones por tipo (Me gusta, Me encanta, Me asombra, Me
  divierte, Me entristece y Me enoja), los comentarios y las veces que se compartió;
- **la reproducción**, solo en videos: el tiempo medio visto, las reproducciones de 3 segundos o
  más y el tiempo total visto;
- **el tiempo visto por edad y sexo, y por país**, solo en videos y solo si Meta lo da (ver FR-022);
- **la vista previa**: el texto, la imagen principal y «Ver publicación en Facebook».

Meta no da por API las veces que se guardó una publicación de Facebook ni los seguidores que ganó.
La ficha los enseña como «No disponible en Facebook».

**Why this priority**: es la ficha exacta que pidió el dueño. Depende de la historia 2.

**Independent Test**: con la clave con los permisos de Facebook, tocar en Contenido una foto y un
video de Klein Merma y comparar cada cifra con la ficha de Business Suite de esa publicación.

**Acceptance Scenarios**:

1. **Given** una publicación de una página, **When** la persona la toca, **Then** se abre su ficha a
   la derecha con el resumen, el público, las interacciones y la vista previa.
2. **Given** la ficha de una foto, **When** se ve, **Then** «Veces que se guardó» y «Seguidores»
   dicen «No disponible en Facebook», y no hay parte de reproducción.
3. **Given** la ficha de un video, **When** se ve, **Then** sale la reproducción y, si Meta lo da,
   el tiempo visto por edad y sexo y por país.
4. **Given** un video con menos de 100 personas en el desglose, **When** se ve la ficha, **Then** el
   desglose por edad y sexo dice que Meta solo lo da desde 100 personas.
5. **Given** una publicación compartida de otra página, **When** se ve la ficha, **Then** la ficha
   dice que Meta no da las cifras de las publicaciones compartidas, en vez de enseñar ceros.

---

### User Story 4 - Ver el resumen de una página de Facebook (Priority: P4)

Añadida el 12/10 (tercera ronda). Con una página elegida, la pestaña Resumen enseña las
estadísticas de la página en el periodo elegido (7, 14 o 30 días), comparadas con el periodo
anterior de la misma duración, como el Resumen de Instagram de la 006. Tiene:

- **los indicadores**, cada uno con su variación: visualizaciones, espectadores, interacciones con
  las publicaciones, visitas a la página, reproducciones de video de 3 segundos o más, tiempo de
  video visto, clics en los botones y la información de contacto, y seguidores ganados y perdidos;
- **los seguidores** de la página hoy (sin variación, porque Meta da el total actual);
- **la serie diaria** de visualizaciones, y la de seguidores ganados y perdidos por día;
- **las reacciones** a las publicaciones del periodo, por tipo;
- **el público** de las visualizaciones: de seguidores frente a otras personas, y orgánicas frente a
  anuncios;
- **los seguidores por país**, los primeros, si Meta lo da;
- **una línea** que dice qué enseña Business Suite y Meta no da por su API (ver FR-033).

Los espectadores son personas distintas, y Meta solo los da por día, por semana o por 28 días. Por
eso no se suman días: en el periodo de 7 días salen los de la semana; en 14 y 30 días salen «No
disponible para este periodo» (FR-029).

**Why this priority**: completa la sección para las páginas. Depende de la historia 2 (las páginas
en el selector) y se hace después de la ficha de Facebook.

**Independent Test**: con la clave con los permisos de Facebook, elegir una página con la tarea
«Estadísticas» (por ejemplo Klein Merma, o Paraíso Renaser si Klein Merma no está asignada), abrir
Resumen con 7 y con 30 días, y comparar cada cifra con lo que da la API de Meta para esos días. Lo
que Business Suite enseña y la API no da sale «No disponible» con su motivo.

**Acceptance Scenarios**:

1. **Given** una página con estadísticas, **When** la persona abre Resumen, **Then** ve los
   indicadores con su variación frente al periodo anterior, la serie diaria, las reacciones por tipo
   y el público.
2. **Given** el periodo de 14 o de 30 días, **When** se ve el indicador de espectadores, **Then** dice
   «No disponible para este periodo» y explica que Meta solo da espectadores por día, semana o
   28 días. Con 7 días, enseña los de la semana.
3. **Given** una página que la clave ve pero sin la tarea «Estadísticas», **When** se abre Resumen,
   **Then** la pantalla dice que falta el permiso de estadísticas para esa página y no enseña cifras.
4. **Given** que Meta falla al pedir el resumen, **When** hay una copia guardada, **Then** se enseña
   con su fecha y el motivo; sin copia, un error claro sin datos inventados.
5. **Given** una métrica que Meta no devuelve o devuelve con error, **When** se ve el resumen,
   **Then** ese indicador dice «No disponible» con el motivo y el resto se ve.
6. **Given** una página para la que Meta responde vacío a los seguidores por país (por ejemplo, con
   menos de 100 seguidores), **When** se ven los seguidores por país, **Then** la pantalla dice «Meta
   no da este dato para esta página», sin inventar ningún país (cuarta ronda, 12/10).
7. **Given** el resumen abierto, **When** la persona pulsa «Actualizar», **Then** las cifras son las
   de Meta en ese momento y la pantalla dice a qué hora se leyeron.

### Edge Cases

- **Una cifra que Meta no da para ese tipo de publicación**: sale «No disponible para este tipo», y
  en Facebook, «No disponible en Facebook». Nunca un 0 inventado.
- **Una cifra que Meta devuelve en blanco o con error para una sola publicación**: esa cifra sale
  «No disponible» con el motivo, y el resto de la ficha se ve.
- **Una publicación antigua sin métricas** (de hace más de dos años, o de antes de que la cuenta
  fuera profesional): la ficha enseña la vista previa y los contadores que Meta todavía da (me
  gusta, comentarios), y dice que Meta ya no guarda sus estadísticas.
- **Una publicación de hace menos de 48 horas**: aviso de que las cifras pueden estar incompletas.
- **Una publicación que se borró en la red** después de cargar la lista: la ficha dice que ya no
  existe en la red y se puede cerrar.
- **Una página sin permisos**: si la clave no tiene los permisos de Facebook, no se ve ninguna
  página y un aviso dice cuáles faltan. Si la clave ve la página pero no tiene permiso para sus
  estadísticas, la página sale en el selector, Contenido enseña las publicaciones sin cifras y la
  ficha dice que falta el permiso de estadísticas para esa página.
- **Meta falla o limita el uso** al abrir una ficha: como en la 006, dos reintentos con espera, y
  luego la última copia buena de esa ficha con su fecha y el motivo. Si no hay copia, un error
  claro sin datos inventados.
- **Una cuenta de Instagram que es también página de Facebook**: salen las dos, cada una en su
  grupo, porque son dos redes con cifras distintas.
- **Me gusta ocultos**: si la cuenta ocultó los me gusta de una publicación, la ficha lo dice.
- **La imagen de la vista previa ya no carga** (Meta firma sus direcciones y caducan): sale un
  hueco con «Imagen no disponible» y el enlace a la red sigue funcionando.
- **El texto de la publicación lleva HTML o caracteres raros**: se enseña como texto, nunca como
  código, como en la 006.
- **Una publicación con contenido protegido por derechos de autor**: Meta no da su imagen. La vista
  previa lo dice y enseña el texto.

## Requirements *(mandatory)*

### Functional Requirements

**La ficha**

- **FR-001**: Tocar una publicación en la pestaña Contenido MUST abrir su ficha en un panel a la
  derecha, sin cambiar de pantalla y sin perder el desplazamiento ni la fila marcada de la lista.
  Esto sustituye el escenario 3 de la historia 2 de la 006.
- **FR-002**: Con la ficha abierta, tocar otra publicación MUST cambiar la ficha. Cerrar con el
  botón o con Escape MUST devolver el foco a la fila.
- **FR-003**: A 1366 × 768 y más, la lista MUST seguir visible al lado de la ficha. En pantallas
  más estrechas la ficha puede tapar la lista, pero se cierra igual.
- **FR-004**: La ficha MUST tener el enlace a la publicación en su red («Ver publicación en
  Instagram» o «Ver publicación en Facebook»), que se abre en otra pestaña.
- **FR-005**: Cada cifra de la ficha MUST venir de Meta en ese momento o de la última copia buena
  de esa ficha. Lo que Meta no entrega MUST salir como «No disponible», con el motivo (tipo de
  publicación, red, antigüedad, permiso, mínimo de personas, fallo de Meta, Meta sin ese dato, o
  nombre todavía sin confirmar). Ninguna cifra MUST
  inventarse ni mostrarse como 0 si Meta no la dio.
- **FR-006**: La ficha MUST decir, una vez y en una línea, qué no da Meta por publicación en esa red
  (la evolución en el tiempo, la comparación con las publicaciones típicas y, en Instagram, el
  público por edad, sexo y país), en vez de dibujar gráficas vacías.
- **FR-007**: El servidor MUST guardar la ficha de cada publicación durante 10 minutos, y
  «Actualizar» en la ficha MUST pedirla de nuevo a Meta. La última ficha buena de cada publicación
  MUST guardarse para enseñarla con su fecha y el motivo si Meta falla.
- **FR-008**: Si la publicación tiene menos de 48 horas, la ficha MUST avisar de que Meta puede
  tardar hasta 48 horas en completar las cifras.
- **FR-009**: La ficha MUST seguir el sistema de diseño de la consola y sus reglas de 40+: letra
  base de 16 px y mínima de 14, contraste del texto secundario de 7:1, y controles de 44 px con el
  dedo y de 40 px con el ratón. Se maneja entera con el teclado.
- **FR-010**: Los números, las fechas y las horas MUST mostrarse con el formato de Perú, en la zona
  horaria de Lima, y los tiempos de reproducción en segundos o minutos. El texto de la publicación
  MUST mostrarse como texto.

**Ficha de Instagram**

- **FR-011**: El resumen de la ficha de Instagram MUST tener: visualizaciones, alcance,
  interacciones, toques en el enlace de la bio después de verla y seguidores ganados. Los dos
  últimos solo existen en posts y carruseles; en reels salen «No disponible para este tipo».
- **FR-012**: La ficha de Instagram MUST desglosar las interacciones en me gusta, comentarios,
  compartidos, guardados y reposts.
- **FR-013**: En posts y carruseles, la ficha MUST mostrar las visitas al perfil y las acciones en
  el perfil por tipo (enlace de la bio, llamar, correo, cómo llegar, mensaje y otras).
- **FR-014**: En reels, la ficha MUST mostrar el tiempo medio de visualización, el tiempo total
  reproducido y el porcentaje que lo saltó en los 3 primeros segundos. En fotos, carruseles y reels,
  el resumen MUST mostrar las visualizaciones en Facebook si Meta las da, y si no, «No disponible»
  (cuarta ronda, 12/10).
- **FR-015**: Si la publicación se promocionó y Meta da un total de visualizaciones, me gusta o
  comentarios con la promoción distinto del orgánico, la ficha MUST enseñar los dos y decir cuál
  incluye la promoción.
- **FR-016**: La vista previa de Instagram MUST tener el texto completo, la imagen o la miniatura
  del video y, en un carrusel, sus imágenes una a una.

**Páginas de Facebook**

- **FR-017**: El selector de la sección MUST enseñar las cuentas de Instagram y las páginas de
  Facebook que la clave puede leer, agrupadas por red. La red y la cuenta o página elegidas se
  recuerdan en ese navegador.
- **FR-018**: Con una página elegida, Contenido MUST mostrar sus últimas 25 publicaciones, en el
  orden de FR-035, con su tipo, su fecha, sus visualizaciones, sus espectadores, sus reacciones,
  sus comentarios, sus compartidos, sus clics y la marca del periodo. ~~Antes: de más a menos
  espectadores~~ (sustituido el 13/10, quinta ronda).
- **FR-019**: Con una página elegida, Resumen MUST mostrar el resumen de la página (historia 4,
  FR-027 a FR-034). Las demás pestañas de la 006 no cambian. ~~Antes: Resumen decía que el resumen
  de páginas todavía no estaba y llevaba a Contenido~~ (sustituido el 12/10, tercera ronda).
- **FR-020**: La sección MUST comprobar qué permisos tiene la clave y, si falta alguno de los de
  Facebook, decir cuáles por su nombre, sin mostrar nunca la clave. Instagram MUST seguir
  funcionando aunque falten los de Facebook.

**Ficha de Facebook**

- **FR-021**: La ficha de Facebook MUST tener:
  - **el resumen**: visualizaciones, espectadores, interacciones (suma de reacciones, comentarios
    y compartidos, dicho en la ficha), clics en el enlace y clics en total. Los clics en total son
    `post_clicks`. **Los clics en el enlace salen «No disponible»** hasta que una respuesta real con
    una publicación con enlace confirme el nombre del tipo en Meta (cuarta ronda, 12/10);
  - **los compartidos**: si Meta no trae `shares`, son 0, porque Meta lo omite cuando nadie la
    compartió (cuarta ronda, 12/10);
  - **el público**: visualizaciones de seguidores frente a otras personas, y orgánicas frente a
    anuncios;
  - **las interacciones**: reacciones por tipo, comentarios y compartidos;
  - **la vista previa**: el texto, la imagen principal y el enlace;
  - «Veces que se guardó» y «Seguidores» como «No disponible en Facebook».
- **FR-022**: En videos de Facebook, la ficha MUST mostrar el tiempo medio visto, las
  reproducciones de 3 segundos o más y el tiempo total visto. Si Meta lo da, MUST mostrar también
  el tiempo visto por edad y sexo y por país (los primeros), llamado «tiempo visto» y no
  «visualizaciones», porque es lo que mide Meta. Con menos de 100 personas, Meta no lo da y la
  ficha lo dice.
- **FR-023**: En una publicación compartida de otra página, la ficha MUST decir que Meta no da sus
  cifras, en vez de enseñar los ceros que devuelve.

**Resumen de una página de Facebook** (tercera ronda, 12/10)

- **FR-027**: Con una página elegida, Resumen MUST usar el mismo periodo que Instagram (7, 14 o 30
  días hasta ahora) y comparar cada indicador con el periodo anterior de la misma duración. Sin el
  periodo anterior, el indicador sale sin variación, nunca con una variación inventada.
- **FR-028**: Los indicadores MUST ser: visualizaciones, espectadores, interacciones con las
  publicaciones, visitas a la página, reproducciones de video de 3 segundos o más, tiempo de video
  visto, clics en los botones y la información de contacto, seguidores ganados, seguidores perdidos
  y el neto. Los seguidores de la página van aparte, como total actual sin variación.
- **FR-029**: Las cifras de personas distintas (los espectadores) MUST salir solo cuando Meta las da
  para ese periodo exacto. Nunca se suman valores diarios de personas distintas. En los periodos que
  Meta no da, salen «No disponible para este periodo» con la explicación.
- **FR-030**: El resumen MUST tener la serie diaria de visualizaciones y la de seguidores ganados y
  perdidos por día, en la hora de Lima.
- **FR-031**: El resumen MUST tener las reacciones a las publicaciones del periodo por tipo, y el
  público de las visualizaciones (de seguidores frente a otras personas, y orgánicas frente a
  anuncios), si Meta lo da.
- **FR-032**: El resumen MUST tener los seguidores por país (los primeros) si Meta lo da. Si Meta lo
  devuelve vacío (con menos de 100 personas no lo da), la pantalla MUST decir «Meta no da este dato
  para esta página», nunca un valor inventado (cuarta ronda, 12/10).
- **FR-033**: El resumen MUST decir, una vez y en una línea, qué enseña Business Suite y Meta no da
  por su API para las páginas (el alcance y los seguidores por edad, sexo y ciudad, y las
  comparaciones con otras páginas o con publicaciones típicas), en vez de dibujar gráficas vacías.
  El CRM MUST NOT pedir métricas que Meta retiró (ver el anexo).
- **FR-034**: El resumen de cada página y periodo MUST guardarse 10 minutos en el servidor, con
  «Actualizar» y la última copia buena si Meta falla, igual que el Resumen de Instagram (FR-013 de la
  006). Si la clave ve la página pero no tiene la tarea «Estadísticas», la pantalla lo dice y no
  enseña cifras.

**El orden de Contenido** (quinta ronda, 13/10)

- **FR-035**: Contenido MUST abrir con las publicaciones de la cuenta de Instagram o de la página de
  Facebook **de la más nueva a la más antigua**, con el título «Publicaciones más recientes» y la
  marca del periodo. Un control de dos botones con `aria-pressed` («Más recientes» y «Más alcance»
  en Instagram, o «Más espectadores» en Facebook), con el aspecto de los del periodo, MUST permitir
  ordenar de más a menos en esa cifra, con las que no la tienen al final; el título pasa a
  «Publicaciones con más alcance» o «Publicaciones con más espectadores». La elección MUST
  recordarse en ese navegador, aparte para cada red. Una página sin la tarea «Estadísticas» va
  siempre por fecha y sin el control. Con la ficha abierta al lado, la lista compacta enseña el
  texto con su tipo y su fecha debajo, y como única cifra el alcance o los espectadores. Sustituye
  el orden por alcance de la 006 (historia 2, escenario 1).

**Lo que no cambia**

- **FR-024**: El CRM MUST solo leer de Meta, también en Facebook: nunca publica, comenta, reacciona
  ni cambia nada en las páginas ni en las cuentas (FR-006 de la 006).
- **FR-025**: La clave de Meta MUST seguir viviendo solo en la configuración del servidor. Ninguna
  respuesta, ningún mensaje de error y ningún registro MUST contenerla, ni la de cada página (FR-005
  de la 006).
- **FR-026**: A la ficha MUST acceder el mismo equipo que a la sección. No hay roles nuevos.

### Key Entities

- **Página de Facebook**: el id, el nombre, la foto y si la clave puede leer sus estadísticas. Se
  lee de Meta y no se guarda.
- **Publicación de Facebook**: el id, el tipo, la fecha, el texto, la imagen principal, el enlace,
  si es compartida de otra página y sus cifras de la lista. Se lee de Meta.
- **Ficha de publicación**: la red, la publicación, cada cifra con su valor o su motivo de «No
  disponible», cuándo se leyó y si es una copia guardada. Se guarda la última ficha buena por
  publicación.
- **Cifra de la ficha**: un nombre, un valor o un «No disponible» con su motivo (tipo, red,
  antigüedad, permiso, mínimo de personas, fallo de Meta, Meta sin ese dato o sin confirmar), y si
  incluye la promoción.
- **Permisos de la clave**: la lista de permisos que tiene la clave y los que faltan para Facebook.
  Nunca la clave.
- **Cuenta de Instagram** (ya existe en la 006): sus publicaciones son las que abren la ficha de
  Instagram.
- **Resumen de página**: la página, el periodo, cada indicador con su valor y el del periodo
  anterior, o su motivo de «No disponible», las series diarias, las reacciones, el público y los
  seguidores por país, cuándo se leyó y si es una copia guardada. Se guarda la última copia buena
  por página y periodo.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: El 100 % de las cifras de las fichas coinciden con las que da Meta para esa
  publicación en ese momento, o están marcadas «No disponible» con su motivo. Ninguna se inventa,
  comprobado en al menos un post, un carrusel y un reel de Instagram, y una foto y un video de
  Facebook.
- **SC-002**: Ninguna cifra que Meta no dio sale como 0, comprobado con un reel (seguidores y
  visitas al perfil) y una foto de Facebook (guardados y seguidores).
- **SC-003**: Con la ficha ya guardada, abrirla tarda menos de 2 segundos. Sin ella, menos de 10.
- **SC-004**: Abrir y cerrar la ficha nunca pierde el desplazamiento ni la fila marcada de la lista.
- **SC-005**: Con una clave sin los permisos de Facebook, el 100 % de las veces la sección dice qué
  permisos faltan, por su nombre, e Instagram sigue funcionando.
- **SC-006**: La clave de Meta y la de cada página no aparecen en ninguna respuesta, ningún error ni
  ningún registro, comprobado con una prueba que las busca.
- **SC-007**: El dueño, con la ficha de una publicación de Klein Merma abierta en Business Suite y
  en el CRM, encuentra en el CRM las mismas cifras del resumen y de las interacciones que la API
  entrega, y lo que falta está explicado en la propia ficha.
- **SC-008**: La ficha cumple las reglas de 40+ de la consola en tema claro y oscuro, a 1366 × 768
  y a 1920 × 1080.
- **SC-009**: El 100 % de las cifras del resumen de una página coinciden con las que da la API de
  Meta para esa página y ese periodo, o están marcadas «No disponible» con su motivo, comprobado con
  7 y con 30 días en al menos una página.
- **SC-010**: Ninguna cifra de personas distintas se obtiene sumando días, y ninguna métrica que
  Meta retiró se pide, comprobado con una prueba que revisa las métricas que pide el lector.
- **SC-011**: Con el resumen de la página ya guardado, abrirlo tarda menos de 2 segundos. Sin él,
  menos de 30, como el de Instagram.
- **SC-012**: El resumen de la página cumple las reglas de 40+ en tema claro y oscuro, a 1366 × 768
  y a 1920 × 1080.

## Qué tiene que hacer el dueño en Meta

Para Instagram (historia 1) **no hace falta nada**: la clave del equipo ya lee las estadísticas de
cada publicación.

Para Facebook (historias 2 y 3), el dueño, con su cuenta de administrador del negocio:

1. **Da las páginas al usuario del sistema.** En la configuración del negocio, en «Usuarios del
   sistema», abre el usuario del sistema de la app «Renaser Command Center» y, en «Asignar
   activos», le asigna cada página que se quiera ver en el CRM (por ejemplo Klein Merma), con el
   permiso de ver estadísticas y contenido. Meta llama a esa tarea «Analizar» (ANALYZE). Sin ella,
   la página se ve pero sin cifras.
2. **Añade a la app los permisos de Facebook**, si no los tiene ya:
   - `pages_show_list`: ver la lista de páginas (la clave ya lo usa hoy para encontrar las cuentas
     de Instagram);
   - `pages_read_engagement`: leer las publicaciones de la página, sus reacciones y sus comentarios;
   - `read_insights`: leer las estadísticas de la página y de sus publicaciones;
   - `pages_read_user_content`: lo pide la documentación de Meta para leer el contenido de la
     página. El sondeo (12/10) no pudo probar sin él, así que **se pide** y el CRM lo comprueba.
3. **Genera una clave nueva del usuario del sistema** que no venza, marcando esos permisos además
   de los que ya tiene (los de Instagram y los de las conversaciones). Ningún permiso que publique,
   responda o cambie algo.
4. **Pone la clave nueva en el servidor**, en la misma variable de hoy (`RENASER_REDES_META_TOKEN`),
   y reinicia. La clave nunca se escribe en el repositorio, en el chat ni en una incidencia.
5. **Comprueba en el CRM** que la sección ya no avisa de permisos que faltan y que salen las
   páginas.

Las fichas de los **reels de Facebook** tienen sus propias cifras (reproducciones, seguidores
ganados), pero la documentación de Meta pide para ellas `pages_manage_engagement`, que es un
permiso de gestión. **No se pide**: lo decidió el dueño el 12/10 (ver Clarifications). Sin él, la ficha de
un reel de Facebook enseña lo que den los demás permisos.

## Assumptions

- **Base**: la 006 ya tiene la sección, el selector de cuentas, la pestaña Contenido con las
  últimas 25 publicaciones de Instagram, la caché de 10 minutos, la copia guardada y el aviso de la
  clave. Esta spec los reutiliza.
- **La clave** es la misma de la 006, la del usuario del sistema de la app «Renaser Command
  Center». No se crea otra app ni otra clave.
- **Lo que da Meta por publicación** (documentación oficial consultada el 12/10/2026, versión de la
  API del CRM: v26.0; ver el anexo):
  - **Instagram** da cifras de toda la vida de la publicación, sin serie en el tiempo y sin desglose
    por edad, sexo ni país. Los únicos desgloses son las acciones en el perfil por tipo y la
    navegación de las historias.
  - **Instagram** no da visitas al perfil ni seguidores ganados en los reels, ni cifras de las
    imágenes sueltas de un carrusel. Guarda las cifras dos años y puede tardar hasta 48 horas.
  - **Instagram retiró** las impresiones (para lo publicado desde el 2 de julio de 2024), `plays`,
    `video_views`, `clips_replays_count` e `ig_reels_aggregated_all_plays_count`. Las sustituye
    «visualizaciones».
  - **Facebook** da cifras de toda la vida de cada publicación. Solo da desglose por edad, sexo y
    país del **tiempo visto de los videos**, no de las visualizaciones, y solo desde 100 personas.
  - **Facebook retiró** en la v25 (y para todas las versiones el 15 de junio de 2026) las
    impresiones por persona de las publicaciones (`post_impressions_unique` y sus variantes) y los
    espectadores únicos de video. Las sustituyen `post_media_view` (visualizaciones) y
    `post_total_media_view_unique` (espectadores), que Meta avisa que no miden lo mismo.
  - **Facebook no da** por publicación los guardados ni los seguidores ganados, salvo en los reels.
- **A confirmar con una llamada real** antes del plan. **Confirmado el 12/10** (sondeo, research
  «Resultados de las llamadas reales»), salvo el nombre del tipo de «clics en el enlace», que sigue
  abierto: no había publicaciones con enlace. Lo que se vio: las publicaciones y las estadísticas de
  una página piden la clave de la página; el desglose de `post_media_view` responde; `post_impressions`
  da error; los videos llegan como `video_inline`, sin reels propios; todas las métricas del resumen
  responden, `page_follows_country` vacío; las retiradas dan error. Lo que se iba a confirmar:
  - los nombres exactos de los tipos de clic de `post_clicks_by_type` (cuál es «clics en el
    enlace»);
  - que el desglose de `post_media_view` por seguidores y por anuncios responde en publicaciones de
    la página;
  - que `post_impressions` (sin «unique») ya no responde en la v26, como marca la referencia;
  - si leer las publicaciones de la propia página pide `pages_read_user_content`;
  - si los reels de Facebook necesitan `pages_manage_engagement` o salen con los demás permisos;
  - **para el resumen de la página** (tercera ronda): que responden en la v26.0 `page_media_view`
    (y sus desgloses `is_from_followers` e `is_from_ads`), `page_total_media_view_unique` con
    `period=week` y `days_28`, `page_post_engagements`, `page_views_total`, `page_video_views`,
    `page_video_view_time`, `page_total_actions`, `page_daily_follows_unique`,
    `page_daily_unfollows_unique`, `page_actions_post_reactions_total`, `page_follows_country` y el
    campo `followers_count` de la página; y que las retiradas (`page_fans`, `page_impressions`,
    `page_impressions_unique`…) devuelven error.
- **Lo que da Meta por página** (tercera ronda; documentación oficial consultada el 12/10/2026, ver
  el anexo):
  - **Da** series por día, y algunas por semana y por 28 días, de visualizaciones, espectadores,
    interacciones con las publicaciones, visitas, reproducciones y tiempo de video, clics en los
    botones, seguidores ganados y perdidos, y reacciones por tipo.
  - **Los espectadores** (personas distintas) solo existen por día, semana o 28 días: no se pueden
    sumar días para 14 o 30.
  - **Retiró**, para todas las versiones, los «me gusta» de la página (`page_fans` y sus desgloses,
    sustituidos por los seguidores), las impresiones y el alcance de la página y de sus
    publicaciones con sus variantes pagadas, virales y orgánicas, y en 2024 los desgloses por edad,
    sexo, ciudad e idioma de visitas, clics y seguidores (`page_follows_gender_age`,
    `page_views_by_age_gender_logged_in_unique`…). Las páginas oficiales de Meta dan fechas
    distintas para algunas de estas retiradas (15/6/2025, 15/11/2025 y 15/6/2026); todas son
    anteriores al 12/10/2026, así que ninguna se pide.
- **Fuera del alcance**, porque Business Suite lo enseña pero Meta no lo da por su API:
  - **la gráfica de visualizaciones acumuladas** desde la publicación (15 min, 4 h…): la API solo
    da el total de toda la vida. No se dibuja ni se estima;
  - **la comparación con las «visualizaciones típicas»** de la cuenta: Meta no da esa curva, y el
    CRM no la inventa;
  - **el público por edad, sexo y país en Instagram**, y en Facebook fuera del tiempo visto de
    videos;
  - **los guardados y los seguidores ganados** de las publicaciones de Facebook (salvo reels);
  - **en el resumen de la página**: el alcance y los seguidores por edad, sexo, ciudad e idioma, los
    «me gusta» de la página, las impresiones, y los espectadores de 14 y 30 días.
- **Fuera del alcance**, por decisión:
  - ~~el resumen de las páginas de Facebook (la pestaña Resumen con una página elegida)~~: **entra
    en esta spec** desde la tercera ronda (historia 4);
  - las conversaciones de Messenger de la página en el resumen: piden `pages_messaging`, que no se
    pide;
  - las historias de Instagram y de Facebook: Meta solo da sus cifras 24 horas y no salen en la
    lista de Contenido;
  - la curva de retención de los videos de Facebook, que Meta sí da, porque Business Suite no la
    enseña en esta ficha;
  - publicar, responder comentarios o cualquier escritura en Meta;
  - otras redes (TikTok).
- **Decidido por el dueño el 12/10** (ver Clarifications): no se guarda una curva propia, no se
  compara con la mediana de las últimas 25 publicaciones y no se pide `pages_manage_engagement`.
  Se pueden retomar en otra spec.
- **Las imágenes de la vista previa** vienen de los dominios de Meta y sus direcciones caducan. El
  plan tiene que comprobar que la política de contenido de la consola las deja cargar, como ya se
  apuntó para la foto de perfil en la 006.
- **«Más espectadores»** en Facebook es el equivalente de «Más alcance» en Instagram. Por defecto,
  las dos van por fecha, la más nueva arriba (quinta ronda, 13/10; FR-035).

## Anexo: lo que da Meta por publicación

Documentación oficial consultada el 12/10/2026. Los ejemplos de la referencia de Instagram usan la
v25.0; el CRM llama a la v26.0, y el cambio de la v26.0 no toca estas métricas.

### Instagram (`GET /{ig-media-id}/insights`, siempre de toda la vida)

| En la ficha | Métrica de Meta | Post e imagen / carrusel | Reel | Historia |
|---|---|---|---|---|
| Visualizaciones | `views` | Sí | Sí | Sí |
| Alcance | `reach` | Sí | Sí | Sí |
| Interacciones | `total_interactions` | Sí | Sí | Sí |
| Me gusta | `likes` | Sí | Sí | — |
| Comentarios | `comments` | Sí | Sí | — |
| Compartidos | `shares` | Sí | Sí | Sí |
| Guardados | `saved` | Sí | Sí | — |
| Reposts | `reposts` (desde el 3/12/2025) | Sí | Sí | Sí |
| Seguidores ganados | `follows` | Sí | No | Sí |
| Visitas al perfil | `profile_visits` | Sí | No | Sí |
| Acciones en el perfil | `profile_activity`, desglose `action_type` | Sí | No | Sí |
| Tiempo medio | `ig_reels_avg_watch_time` | — | Sí | — |
| Tiempo total | `ig_reels_video_view_total_time` | — | Sí | — |
| Saltado en 3 s | `reels_skip_rate` (desde el 3/12/2025) | — | Sí | — |
| Visualizaciones en Facebook | `facebook_views`, `crossposted_views` | Sí (solo `facebook_views`) | Sí | Sí (solo `facebook_views`) |
| Con promoción | `total_views`, `total_likes`, `total_comments` | Sí | Sí | Solo `total_views` |
| Toques en enlaces | `link_clicks` | — | — | Sí |

Además, el objeto de la publicación da `caption`, `media_type`, `media_product_type`, `media_url`,
`thumbnail_url`, `permalink`, `timestamp`, `like_count`, `comments_count`, `children` (carrusel) y,
desde el 22/04/2026, contadores como `saved_count`, `shares_count` y `reposts_count`.

Retiradas: `impressions` (lo publicado desde el 2/7/2024), `video_views` (v21, todas las versiones
desde el 8/1/2025), `plays`, `clips_replays_count` e `ig_reels_aggregated_all_plays_count` (v22,
todas las versiones desde el 21/4/2025).

Permisos (con inicio de sesión de Facebook, los que ya tiene la clave): `instagram_basic`,
`instagram_manage_insights`, `pages_read_engagement` y `pages_show_list`.

### Facebook (`GET /{page-post-id}/insights`, de toda la vida salvo donde se dice)

| En la ficha | Métrica de Meta | Nota |
|---|---|---|
| Visualizaciones | `post_media_view` | Desgloses `is_from_followers` e `is_from_ads` (confirmados: valores `"1"`/`"0"`) |
| Espectadores | `post_total_media_view_unique` | Sustituye a `post_impressions_unique`. Con `period=lifetime`: sin él, Meta añade una entrada `day` en 0 |
| Reacciones por tipo | `post_reactions_by_type_total` y `post_reactions_*_total` | «Me gusta» incluye «Me importa» |
| Clics en total | `post_clicks` | |
| Clics en el enlace | `post_clicks_by_type` | Tipo exacto **sin confirmar** (no había publicaciones con enlace; se vieron `other clicks` y `photo view`). «No disponible» hasta verlo |
| Comentarios y compartidos | Campos de la publicación (`comments` con su total, `shares`) | No son métricas de estadísticas. Sin `shares`, 0 |
| Tiempo medio visto (video) | `post_video_avg_time_watched` | En milisegundos; 0 en videos compartidos |
| Reproducciones de 3 s (video) | `post_video_views` | También por día |
| Tiempo total visto (video) | `post_video_view_time` | También por día |
| Tiempo visto por edad y sexo (video) | `post_video_view_time_by_age_bucket_and_gender` | Desde 100 personas |
| Tiempo visto por país (video) | `post_video_view_time_by_country_id` | Los 45 primeros |

Retiradas (v25.0, todas las versiones el 15/6/2026): `post_impressions_unique`,
`post_impressions_paid_unique`, `post_impressions_fan_unique`, `post_impressions_organic_unique`,
`post_impressions_viral_unique`, `post_impressions_nonviral_unique`, `post_video_views_unique`,
`post_video_views_organic_unique` y `post_video_views_paid_unique`. La referencia marca también
`post_impressions` como obsoleta desde la v25 (a confirmar con una llamada real).

Reels de Facebook (`GET /{video-id}/video_insights`): `blue_reels_play_count`,
`fb_reels_total_plays`, `fb_reels_replay_count`, `post_video_avg_time_watched`,
`post_video_followers`, `post_video_likes_by_reaction_type`, `post_video_social_actions` y
`post_video_view_time`. La referencia pide `pages_manage_engagement` y `read_insights`.

No hay métrica por publicación de guardados, ni de seguidores ganados (salvo reels), ni serie de
las primeras horas.

Permisos: `read_insights` y `pages_read_engagement` (y sus dependencias, `pages_show_list`), con una
clave de página de alguien que pueda hacer la tarea ANALYZE. Leer el feed de la página lista también
`pages_read_user_content`. **La clave de la página es obligatoria** (sondeo del 12/10): con la del
usuario del sistema, `/{pagina}/posts` y las estadísticas dan 190 o 210.

### Facebook, la página (`GET /{page-id}/insights`; tercera ronda)

Documentación oficial consultada el 12/10/2026. **Confirmado con llamadas reales el 12/10**, con la
clave de la página: todo responde con `period=day` y 60 días; `page_follows_country` responde vacío
en la página probada.

| En el resumen | Métrica de Meta | Periodos | Nota |
|---|---|---|---|
| Visualizaciones | `page_media_view` | day, week, days_28 | Sustituye a `page_impressions`. Desgloses `is_from_followers` e `is_from_ads` |
| Espectadores | `page_total_media_view_unique` | day, week, days_28 | Sustituye a `page_impressions_unique`. Personas distintas: no se suman días |
| Interacciones con publicaciones | `page_post_engagements` | day, week, days_28 | |
| Visitas a la página | `page_views_total` | day, week, days_28 | |
| Reproducciones de 3 s | `page_video_views` | day, week, days_28 | |
| Tiempo de video visto | `page_video_view_time` | day | En milisegundos |
| Clics en botones y contacto | `page_total_actions` | day, week, days_28 | |
| Seguidores ganados | `page_daily_follows_unique` | day, week, days_28 | Estimada |
| Seguidores perdidos | `page_daily_unfollows_unique` | day, week, days_28 | Estimada |
| Reacciones por tipo | `page_actions_post_reactions_total` (y `page_actions_post_reactions_*_total`) | day | Un objeto por tipo cada día; `{}` sin reacciones |
| Seguidores por país | `page_follows_country` | — | Sustituye a `page_fans_country`. Desde 100 personas; vacío, «Meta no da este dato para esta página» |
| Seguidores hoy | Campo `followers_count` de la página | — | Total actual, sin serie |

Retiradas para todas las versiones (no se piden):

- **en 2024** (14/3/2024): `page_engaged_users`, `page_consumptions`, `page_positive_feedback*`,
  `page_follows_gender_age`, `page_fans_gender_age`, `page_views_by_age_gender_logged_in_unique`,
  `page_views_logged_in_total` y unas sesenta más de desgloses por edad, sexo, ciudad, idioma y
  origen;
- **después**: `page_impressions_unique` y sus variantes pagadas, virales y no virales,
  `page_posts_impressions*`, `page_video_views_unique`, `page_fans`, `page_fans_locale`,
  `page_fans_city`, `page_fans_country`, `page_fan_adds*`, `page_fan_removes*`,
  `page_impressions`, `page_impressions_paid`, `page_impressions_viral` y
  `page_impressions_nonviral`. Las páginas de Meta dan fechas distintas (15/6/2025, 15/11/2025 y
  15/6/2026), todas anteriores a esta spec.

Permisos: `read_insights` y `pages_read_engagement`, con la tarea ANALYZE en la página. Los
desgloses demográficos solo salen desde 100 personas.

### Fuentes

- Instagram, estadísticas de una publicación:
  <https://developers.facebook.com/docs/instagram-platform/reference/instagram-media/insights>
- Instagram, campos de una publicación:
  <https://developers.facebook.com/docs/instagram-platform/reference/instagram-media>
- Instagram, registro de cambios:
  <https://developers.facebook.com/docs/instagram-platform/changelog>
- Facebook, métricas de páginas y publicaciones:
  <https://developers.facebook.com/docs/graph-api/reference/insights>
- Facebook, estadísticas de una publicación:
  <https://developers.facebook.com/docs/graph-api/reference/post/insights/>
- Facebook, publicaciones de una página:
  <https://developers.facebook.com/docs/graph-api/reference/page/feed> y
  <https://developers.facebook.com/docs/graph-api/reference/pagepost/>
- Facebook, estadísticas de video y reels:
  <https://developers.facebook.com/docs/graph-api/reference/video/video_insights/>
- Cambios de la v25.0 y de la v26.0:
  <https://developers.facebook.com/docs/graph-api/changelog/version25.0> y
  <https://developers.facebook.com/docs/graph-api/changelog/version26.0>
- Permisos: <https://developers.facebook.com/docs/permissions>
- Tareas de una página (ANALYZE): <https://developers.facebook.com/docs/pages-api/overview>
- Facebook, estadísticas de la página (guía y aviso de retiradas):
  <https://developers.facebook.com/docs/platforminsights/page>
- Facebook, métricas retiradas de las estadísticas de páginas y publicaciones:
  <https://developers.facebook.com/documentation/pages-api/platforminsights/page/deprecated-metrics>
