# Feature Specification: Editor del flyer, simple y tipo Canva

Estado: borrador

**Feature Branch**: `005-editor-flyer`

**Created**: 2026-10-07

**Status**: Draft

**Input**: User description: «la interfaz de flyers se ve muy complicada de entender, tipo canva en
caso se requiera editar» (Andy, dueño de CRM y flyers, 07/10/2026). Rediseña la pantalla del flyer
de la spec 003 (`specs/Draft/003-flyers-de-campana`) y le añade la edición libre de la maquetación.

## Clarifications

### Session 2026-10-07

Entrevista con el dueño al cerrar la 003.

- Q: ¿El rediseño va en la 003 o en una spec nueva? → A: En una spec nueva, la 005, después de
  cerrar la 003. La 003 sale con su PR tal como está.
- Q: ¿Cómo es la pantalla? → A: Como Canva: el flyer grande en el centro; a la izquierda, pestañas
  (Diseños, Texto, Foto, Datos y Chat); arriba, el formato y «Descargar»; abajo, una tira con las
  versiones y «Generar».
- Q: Al editar «tipo Canva», ¿cuánta libertad hay? → A: Además de tocar el texto sobre el propio
  flyer, se mueven los bloques y se cambia su tamaño.
- Q: Cuando alguien mueve o agranda un bloque, ¿cómo se guarda? → A: Como ajustes de la versión
  abierta, sin crear otra versión. Como la 003 dice que una versión es inmutable (FR-012), esta spec
  separa el texto, que sigue inmutable, de la maquetación, que se puede cambiar (FR-012 enmendado,
  más abajo).
- Q: ¿La maquetación se hace una vez o por formato? → A: Por formato. Vertical, cuadrado e historia
  se acomodan cada uno; lo que se mueve en uno no toca los otros.
- Q: ¿Qué límites pone el lienzo al mover? → A: Libre, con avisos. Se puede mover todo a cualquier
  sitio; la pantalla avisa si algo queda fuera, tapa otro bloque o cae en una franja, pero deja
  descargar.
- Q: ¿Se pueden cambiar colores y letras? → A: Libres: cualquier color con un selector y las letras
  que ya carga la consola. El contraste y la marca quedan a criterio de quien edita.
- Q: En la pestaña Diseños, ¿qué pasa al elegir otro diseño para la versión abierta? → A: Nace una
  versión nueva con el mismo texto en el diseño elegido, sin llamar a la IA y con las comprobaciones
  de siempre. La de antes no se pierde, y el diseño de cada versión sigue fijo, como en la 003.

## Glosario

Los términos de la 003 (campaña, flyer, contenido, datos del evento, ángulo, diseño, versión, en
uso, formato, hallazgo, foto de marca, fondo sintético, chat con el agente) valen igual. Esta spec
añade:

- **Lienzo**: el flyer grande en el centro de la pantalla, en el formato elegido, donde se ve y se
  edita.
- **Bloque**: cada pieza que se puede seleccionar en el lienzo. Según el diseño, son: el
  antetítulo, el titular (las dos mitades juntas), la bajada, la pregunta, las etiquetas, los
  puntos, el botón, el pie, la nota de margen, los datos del evento, la marca, quien da la sesión
  y su rol, el programa, la tarjeta de datos y la foto. En el dorado, la tarjeta reúne el programa,
  el punto, la fecha, la sede, la modalidad y los cupos. Los adornos de un
  bloque (líneas, iconos, el borde de la tarjeta) se mueven con él. El fondo no es un bloque: no se
  mueve, pero su color se puede cambiar.
- **Maquetación**: dónde va cada bloque, de qué tamaño, con qué color y con qué letra y tamaño de
  letra. Hay una por formato y por versión. Una versión sin maquetación propia usa la de su diseño.
- **Maquetación del diseño**: la que trae cada uno de los cuatro diseños de la 003, la de hoy.
  «Restablecer» vuelve a ella.
- **Aviso de maquetación**: lo que la pantalla señala cuando un bloque queda fuera del lienzo, tapa
  otro, cae en las franjas de la historia que tapa Instagram, el texto no cabe en su bloque o el
  contraste es bajo. Avisa, pero no bloquea. No es un hallazgo de la 003.
- **Tira de versiones**: la fila de miniaturas abajo del lienzo, con todas las versiones de la
  campaña.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Ver, elegir y descargar en una sola pantalla (Priority: P1)

Marketing abre el flyer de una campaña y lo ve todo en una pantalla que no hay que recorrer: el flyer
grande al centro; arriba, el nombre de la campaña, el formato y «Descargar»; abajo, la tira de
versiones con la que está en uso marcada y «Generar». Toca una miniatura y el lienzo la muestra;
cambia de formato y el lienzo cambia; descarga y se lleva el PNG. Lo que hoy obliga a bajar por una
página larga (miniaturas, versión abierta, editor, ajustes, chat e historial, uno debajo de otro)
queda a un toque.

**Why this priority**: Es la queja del dueño: la pantalla de hoy se ve muy complicada. Sin editar
nada, esta historia ya cubre lo que más se hace (generar, comparar, poner en uso y descargar) y es
entregable sola.

**Independent Test**: Con una campaña lista para el flyer, generar las cuatro versiones, tocar cada
miniatura, cambiar los tres formatos, poner una en uso y descargar los tres PNG, sin desplazar la
página en una pantalla de 1366 × 768.

**Acceptance Scenarios**:

1. **Given** una campaña con flyer, **When** la persona lo abre, **Then** ve el lienzo con la
   versión en uso (o la última, si ninguna está en uso), la barra de arriba y la tira de versiones,
   todo sin desplazar la página.
2. **Given** la tira de versiones, **When** la persona toca una miniatura, **Then** el lienzo
   muestra esa versión en el formato elegido, y la miniatura dice su número, su ángulo, su diseño,
   si está en uso, su valoración y si tiene hallazgos abiertos.
3. **Given** una versión abierta, **When** la persona elige cuadrado o historia arriba, **Then** el
   lienzo cambia de formato sin llamar a la IA y en menos de 2 segundos.
4. **Given** una versión sin hallazgos abiertos, **When** la persona pulsa «Descargar», **Then**
   recibe el PNG del formato elegido, idéntico al lienzo, y puede descargar los otros dos formatos
   sin cambiar de pantalla.
5. **Given** una versión con hallazgos abiertos, **When** la persona la abre, **Then** el lienzo
   muestra un aviso con cada hallazgo, «Corregir» y «Descartar con motivo», y «Descargar» está
   desactivado con el motivo a la vista.
6. **Given** la tira, **When** la persona pulsa «Generar», **Then** la pantalla dice que son cuatro
   llamadas a la IA, y las cuatro versiones nuevas entran en la tira y la primera se abre en el
   lienzo.
7. **Given** una versión abierta, **When** la persona la marca «Sirve», «No sirve» o «Poner en
   uso», **Then** lo hace desde el propio lienzo o la tira, con las mismas reglas de la 003
   (FR-013 y FR-014).
8. **Given** una campaña archivada, **When** la persona abre el flyer, **Then** puede ver, cambiar
   de formato y descargar, pero no generar ni editar, y la pantalla dice por qué.

---

### User Story 2 - Las herramientas en pestañas: Diseños, Texto, Foto, Datos y Chat (Priority: P1)

A la izquierda del lienzo, cinco pestañas reúnen lo que la 003 ya hace, cada cosa en su sitio:
**Diseños**, para los cuatro diseños; **Texto**, para corregir el contenido con su formulario;
**Foto**, para subir la foto, su encuadre y el fondo sintético; **Datos**, para los días que
anuncia el flyer, quien da la sesión, su rol, los cupos y la modalidad; y **Chat**, para pedir
cambios al agente. Una sola pestaña está abierta a la vez, y lo que cambia se ve al momento en el
lienzo.

**Why this priority**: Sin esto, la pantalla nueva pierde lo que la 003 ya hace. Junto con la
historia 1, deja la 003 entera en la pantalla nueva, sin edición libre todavía.

**Independent Test**: Hacer desde las pestañas todo lo que hoy se hace en la página larga: corregir
el titular, subir una foto y cambiar su encuadre, pedir un fondo, limitar los días, escribir el rol
y los cupos y pedir un cambio por chat, viendo cada cambio en el lienzo.

**Acceptance Scenarios**:

1. **Given** la pestaña Texto, **When** la persona corrige un campo y lo guarda, **Then** nace una
   versión nueva con las comprobaciones de siempre (FR-015 de la 003) y el lienzo la abre.
2. **Given** la pestaña Foto, **When** la persona sube una foto o cambia el encuadre, **Then** el
   lienzo la muestra al momento, con las reglas de FR-017 a FR-023 de la 003.
3. **Given** la pestaña Datos, **When** la persona limita los días o escribe el rol, los cupos o la
   modalidad, **Then** el lienzo cambia al momento y valen los avisos y bloqueos de FR-027 y FR-039
   de la 003.
4. **Given** la pestaña Chat, **When** la persona pide un cambio, **Then** ocurre lo de la historia
   7 de la 003, y la versión nueva se abre en el lienzo y entra en la tira.
5. **Given** la pestaña Diseños, **When** la persona la abre, **Then** ve los cuatro diseños con la
   versión abierta, con el suyo marcado; al elegir otro, nace una versión nueva con el mismo texto
   en ese diseño, sin llamar a la IA, con las comprobaciones de siempre, y el lienzo la abre.
6. **Given** la IA no disponible, **When** la persona genera o pide un cambio por chat, **Then** ve
   el aviso de la 003 (FR-016 y FR-042) y la pestaña Texto se abre para escribir a mano.

---

### User Story 3 - Mover y cambiar el tamaño de los bloques, por formato (Priority: P2)

Si el flyer no queda como quiere, la persona toca un bloque en el lienzo, lo arrastra a otro sitio
o lo agranda desde sus esquinas, como en Canva. Lo hace en el formato que está viendo: si mueve el
titular en la historia, el vertical y el cuadrado no cambian. Lo movido se guarda en la misma
versión, sin crear otra, y se ve igual en la descarga. Si un bloque queda fuera, tapa otro o cae en
las franjas de la historia, la pantalla lo avisa, pero deja seguir y descargar.

**Why this priority**: Es la parte «tipo Canva» que pidió el dueño. Va después de las historias 1 y
2 porque solo hace falta cuando el diseño no basta.

**Independent Test**: En una versión abierta, mover el titular y agrandar la foto en la historia,
volver a abrir la versión y ver el cambio; comprobar que el vertical y el cuadrado no cambiaron, que
no nació ninguna versión, que el PNG de la historia sale igual que el lienzo y que lo mismo se puede
hacer solo con el teclado.

**Acceptance Scenarios**:

1. **Given** una versión abierta, **When** la persona toca un bloque, **Then** el bloque queda
   seleccionado, con su marco y sus asas, y una barra junto a él ofrece sus opciones.
2. **Given** un bloque seleccionado, **When** la persona lo arrastra o tira de una de sus asas,
   **Then** el bloque sigue al puntero sin retraso perceptible, y unas guías ayudan a alinearlo
   con los bordes y el centro del lienzo y con los otros bloques.
3. **Given** un cambio en la historia, **When** la persona cambia a vertical o cuadrado, **Then**
   esos formatos siguen como estaban.
4. **Given** un cambio de maquetación, **When** pasan unos segundos sin otro cambio o la persona
   cambia de versión, de formato o de pantalla, **Then** el cambio queda guardado en la versión
   abierta, la pantalla dice «Guardado» y no nace ninguna versión.
5. **Given** un bloque que queda fuera del lienzo, tapa otro o cae en los 250 px de arriba o de
   abajo de la historia, **When** la persona lo suelta, **Then** el bloque y el lienzo muestran el
   aviso, con qué pasa y en qué bloque, y «Descargar» sigue disponible.
6. **Given** varios cambios, **When** la persona pulsa «Deshacer» o «Rehacer» (o Ctrl+Z y
   Ctrl+Mayús+Z), **Then** la maquetación vuelve atrás o adelante, paso a paso.
7. **Given** un bloque o un formato cambiados, **When** la persona pulsa «Restablecer» en el bloque
   o en el formato, **Then** ese bloque, o el formato entero, vuelve a la maquetación del diseño.
8. **Given** un bloque seleccionado con el teclado, **When** la persona pulsa las flechas, **Then**
   el bloque se mueve un paso; con Mayús, un paso mayor; y con las combinaciones que la pantalla
   indica, cambia de tamaño. La barra del bloque también deja escribir su posición y su tamaño.
9. **Given** la versión en uso, **When** la persona cambia su maquetación, **Then** sigue en uso y
   la pantalla avisa que el flyer en uso cambió, para que se vuelva a descargar si ya se había
   compartido.

---

### User Story 4 - Tocar el texto sobre el flyer y escribir (Priority: P3)

En vez de ir a la pestaña Texto, la persona toca dos veces el titular en el lienzo y lo escribe ahí
mismo. Al terminar, el sistema crea una versión nueva, como cualquier corrección a mano, con las
comprobaciones de siempre, y esa versión conserva la maquetación que tenía la anterior.

**Why this priority**: Es más directo que el formulario, pero la pestaña Texto ya permite lo mismo
(historia 2).

**Independent Test**: Tocar dos veces el titular, cambiarlo y salir; comprobar que nace la versión
siguiente, con el titular nuevo y la misma maquetación en los tres formatos; que la anterior sigue
igual; y que un texto que pasa del límite de su campo no se guarda.

**Acceptance Scenarios**:

1. **Given** un bloque del contenido (antetítulo, titular, bajada, pregunta, etiquetas, puntos,
   botón, pie o nota de margen), **When** la persona lo toca dos veces, **Then** puede escribir en
   él, con el contador del límite de su campo (FR-002 de la 003) a la vista.
2. **Given** un texto editado en el lienzo, **When** la persona sale del bloque o pulsa Intro,
   **Then** nace una sola versión nueva con todo lo cambiado, marcada como corregida por una
   persona, con su maquetación copiada de la base, y pasa las comprobaciones de la 003.
3. **Given** un texto editado, **When** la persona pulsa Esc, **Then** el cambio se descarta y no
   nace ninguna versión.
4. **Given** los datos del evento, el programa, la marca o la tarjeta de datos, **When** la persona
   los toca dos veces, **Then** no se escriben en el lienzo: la pantalla dice de dónde salen y lleva
   a la pestaña Datos o a la campaña.
5. **Given** un texto que no cabe en su bloque, **When** se guarda, **Then** el lienzo lo avisa
   como aviso de maquetación, sin bloquear.

---

### User Story 5 - Colores y letras libres (Priority: P3)

Con un bloque seleccionado, la persona le cambia el color con un selector o la letra, entre las que
ya carga la consola, y el tamaño de la letra. También puede cambiar el color del fondo. Se guarda
como parte de la maquetación de ese formato. Si el texto queda con poco contraste sobre el fondo,
la pantalla lo avisa sin impedirlo.

**Why this priority**: Es lo último que se toca y la parte con más riesgo para la marca, así que va
al final.

**Independent Test**: Cambiar el color y la letra del titular y el color del fondo en el vertical;
comprobar que el cuadrado y la historia no cambiaron, que el PNG sale igual que el lienzo y que
un texto gris claro sobre fondo crema muestra el aviso de contraste.

**Acceptance Scenarios**:

1. **Given** un bloque de texto seleccionado, **When** la persona elige un color, una letra o un
   tamaño de letra, **Then** el lienzo cambia al momento y queda guardado en la maquetación de ese
   formato.
2. **Given** el titular, **When** la persona cambia sus colores, **Then** puede dar uno a cada
   mitad, como el acento de los diseños.
3. **Given** un texto cuyo contraste con lo que tiene detrás es menor que el mínimo de lectura,
   **When** queda así, **Then** la pantalla muestra el aviso de contraste en ese bloque, sin
   bloquear la descarga.
4. **Given** un bloque con colores cambiados, **When** la persona pulsa «Restablecer», **Then**
   vuelve a los colores y la letra de su diseño.

### Edge Cases

- **Versiones de antes de esta spec**: no tienen maquetación propia y se ven con la de su diseño.
  La primera vez que alguien las mueve, empiezan a tenerla.
- **Versión nueva desde el texto** (Texto, lienzo o chat): copia la maquetación de su base en los
  tres formatos. Si el texto nuevo no cabe donde estaba, se avisa sin bloquear. Las cuatro versiones
  de una generación, y la que nace de elegir otro diseño, empiezan con la maquetación de su diseño:
  los bloques de un diseño no son los de otro.
- **La foto**: mover o agrandar el bloque de la foto cambia su marco; el encuadre de dentro sigue
  siendo el de la 003 (izquierda, centro o derecha). Sin foto ni fondo, el bloque de la foto no
  aparece, y su maquetación se conserva para cuando haya foto.
- **Datos que cambian**: si cambian los días de la campaña o los datos de FR-039, el bloque cambia
  de texto pero conserva su sitio y su tamaño. Si ya no cabe, se avisa.
- **Un bloque que se vacía**: si una corrección deja vacío un campo opcional (la pregunta, el pie),
  su bloque desaparece del lienzo y su maquetación se conserva.
- **Un bloque fuera del lienzo**: se avisa y se puede descargar, aunque en la imagen no se vea.
  Para encontrarlo, la barra del bloque deja traerlo al centro.
- **Dos personas a la vez**: si otra persona guardó la maquetación de la misma versión y formato
  desde que se abrió, al guardar se avisa y se ofrece cargar la suya o quedarse con la propia, que
  pisa la otra. Nada se mezcla en silencio.
- **Sin conexión al guardar**: la pantalla dice «Sin guardar», conserva el cambio y lo reintenta;
  al salir con cambios sin guardar, pregunta.
- **Pantallas pequeñas**: por debajo de 1280 × 640 px la pantalla se apila con el flyer arriba
  (FR-101), y se sigue editando desde 1024 px de ancho. Por debajo de 1024 px, el flyer se ve, se
  cambia de versión y formato y se descarga, pero no se mueven bloques (la edición en el móvil queda
  fuera).
- **Campaña archivada**: la maquetación se ve y se descarga, pero no se cambia.
- **Hallazgos**: la maquetación no los abre ni los cierra. Solo el texto y los datos los producen
  (FR-010 de la 003).
- **Descargar con avisos**: se descarga tal como se ve, con lo que tape la interfaz de Instagram en
  la historia. La pantalla lo recuerda junto al botón, una vez por descarga, sin pedir confirmación.

## Requirements *(mandatory)*

### Functional Requirements

**Pantalla**

- **FR-101**: La pantalla del flyer MUST tener el lienzo en el centro; arriba, el nombre de la
  campaña, el selector de formato (vertical, cuadrado, historia) y «Descargar»; a la izquierda, las
  pestañas Diseños, Texto, Foto, Datos y Chat; y abajo, la tira de versiones con «Generar». Reemplaza
  la página larga de la 003.
  *(Decisión del dueño del 12/10: esta rejilla va desde 1280 × 640 px. Por debajo, la pantalla se
  apila y la página se desplaza: la barra, el flyer arriba y grande con la columna de la versión
  debajo, la tira y las pestañas. Motivo: en 1024 × 625, con el menú lateral de la consola, las tres
  columnas dejaban el lienzo en unos 80 px. La capa de edición sigue desde 1024 px de ancho, también
  sobre el flyer apilado.)*
- **FR-102**: En una pantalla de 1366 × 768 o mayor, todo lo de FR-101 MUST verse sin desplazar la
  página. Solo se desplaza dentro de una pestaña o de la tira.
- **FR-103**: La tira de versiones MUST mostrar todas las versiones de la campaña, de la más nueva a
  la más vieja, cada una con su miniatura en el formato elegido, su número, su ángulo, su diseño, si
  está en uso, su valoración y si tiene hallazgos abiertos. Tocar una la abre en el lienzo.
  *(Desde FR-129, la valoración ya no se ve.)*
- **FR-104**: Desde el lienzo o la tira, la persona MUST poder poner en uso, valorar («sirve» o «no
  sirve», con motivo) y ver el origen, la fecha y el costo de la versión abierta, con las reglas de
  FR-013 y FR-014 de la 003. El costo de IA de la campaña (FR-032 de la 003) MUST seguir a la vista.
  *(Desde FR-129 no se valora en la pantalla: solo «Recuperarla» para una versión que ya era «no
  sirve».)*
- **FR-105**: Los hallazgos abiertos de la versión abierta MUST verse sobre el lienzo, cada uno con
  «Corregir» y «Descartar con motivo», y «Descargar» MUST estar desactivado con el motivo mientras
  haya alguno (FR-011 de la 003).
- **FR-106**: «Generar» MUST decir antes de empezar que son cuatro llamadas a la IA, y al terminar
  abrir la primera versión nueva en el lienzo.
- **FR-107**: Las pestañas MUST reunir lo que la 003 ya hace, con sus mismas reglas: **Texto**, la
  corrección a mano (FR-015); **Foto**, la foto, su encuadre y el fondo sintético (FR-017 a FR-023);
  **Datos**, los días que se anuncian, quien da la sesión, su rol, los cupos y la modalidad (FR-027
  y FR-039); **Chat**, el chat con el agente (FR-040 a FR-042). Lo que cambia en una pestaña MUST
  verse en el lienzo al momento.
- **FR-108**: La pestaña Diseños MUST mostrar los cuatro diseños de la 003 con el texto de la versión
  abierta, con el suyo marcado. Elegir otro MUST crear una versión nueva con el mismo contenido, la
  misma dirección de foto y el mismo ángulo en el diseño elegido, marcada como hecha por una
  persona, sin llamar a la IA y con las comprobaciones de la 003 (FR-010 y FR-011). Si la base
  estaba en uso y la nueva sale sin hallazgos, pasa a estar en uso, como con FR-015 de la 003. La
  versión de antes no cambia.
- **FR-109**: Las herramientas de la pantalla (no el contenido del flyer) MUST cumplir las reglas de
  legibilidad de la consola: letra base de 16 px y mínima de 14, controles de 44 px con el dedo y de
  40 px con el ratón, y el tema oscuro.

**Maquetación**

- **FR-110**: La persona MUST poder seleccionar cualquier bloque del lienzo, moverlo y cambiar su
  tamaño, con el ratón y con el teclado. Con el teclado, las flechas lo mueven un paso, con Mayús un
  paso mayor, y la pantalla indica cómo cambiar el tamaño. La barra del bloque MUST dejar escribir
  su posición y su tamaño.
- **FR-111**: Al mover, el lienzo MUST mostrar guías para alinear con los bordes y el centro del
  lienzo y con los otros bloques. No impide soltar el bloque en ningún sitio.
- **FR-112**: La maquetación MUST ser propia de cada formato: un cambio en uno MUST NOT cambiar los
  otros dos.
- **FR-113**: La maquetación MUST guardarse en la versión abierta, sin crear una versión nueva y sin
  llamar a la IA. Se guarda sola unos segundos después del último cambio, y también al cambiar de
  versión, de formato o de pantalla. La pantalla MUST decir si está «Guardado», «Guardando…» o
  «Sin guardar».
- **FR-114**: La persona MUST poder deshacer y rehacer, paso a paso, los cambios de maquetación de la
  sesión, y restablecer un bloque o un formato entero a la maquetación del diseño.
- **FR-115**: La persona MUST poder cambiar libremente el color de cada bloque, cada mitad del
  titular por separado, y el color del fondo, con un selector; y la letra y el tamaño de letra de
  cada bloque de texto, entre las letras que ya carga la consola. Subir letras nuevas queda fuera.
- **FR-116**: La pantalla MUST avisar, en el bloque y en el lienzo, cuando un bloque queda fuera del
  lienzo en todo o en parte, tapa otro bloque, cae en los 250 px de arriba o de abajo de la historia
  (FR-024 de la 003), su texto no cabe o su contraste de texto es bajo. Los avisos MUST NOT impedir
  guardar ni descargar.
- **FR-117**: La maquetación MUST NOT añadir ni quitar elementos del flyer, ni cambiar sus textos:
  siguen siendo los de FR-029 de la 003. Ningún bloque se borra desde el lienzo; un campo opcional
  se quita corrigiendo el texto.
- **FR-118**: Una versión nueva que nace de un cambio de texto (Texto, lienzo o chat) MUST copiar la
  maquetación de su base en los tres formatos, en la misma operación que la crea: una versión nueva
  nunca queda sin la maquetación de su base, aunque se cierre la pestaña o falle la red. Las
  versiones de una generación, las que nacen de cambiar de diseño (FR-108) y las anteriores a esta
  spec MUST usar la maquetación de su diseño.
- **FR-119**: Si cambian los datos que pinta un bloque (días, quien da la sesión, FR-039), el bloque
  MUST conservar su sitio y su tamaño, y avisar si su texto ya no cabe.

**Texto en el lienzo**

- **FR-120**: La persona MUST poder escribir directamente en los bloques del contenido (FR-002 de la
  003), con el contador de su límite. Al salir del bloque o pulsar Intro MUST nacer una sola versión
  nueva, como una corrección a mano (FR-015 de la 003), con todas sus comprobaciones; con Esc el
  cambio se descarta. Un texto que pasa del límite de su campo MUST NOT guardarse.
- **FR-121**: Los bloques que no son contenido (datos del evento, programa, marca y tarjeta de
  datos) MUST NOT escribirse en el lienzo: la pantalla MUST decir de dónde salen y llevar a la
  pestaña Datos o a la campaña.

**Descarga**

- **FR-122**: Cada PNG MUST salir con la maquetación guardada de su formato, idéntico al lienzo y con
  las medidas exactas de la 003 (FR-024 y FR-025).
- **FR-123**: Si la maquetación de una versión cambió después de descargarla, el sistema MUST
  avisarlo al abrir el flyer, igual que con los datos de la campaña (FR-028 de la 003).

**Cambios a la spec 003**

- **FR-124**: FR-012 de la 003 queda así: «Cada versión MUST ser nueva, con su ángulo, su diseño, su
  contenido, su dirección de foto, su origen, su fecha y su costo, y todo eso es inmutable. La
  maquetación de cada formato (FR-110 a FR-115 de la 005) es lo único que se cambia sobre la misma
  versión.» El glosario de la 003 («Versión… Es inmutable») se lee con esta excepción.
- **FR-125**: FR-024 y SC-005 de la 003 siguen valiendo para la maquetación del diseño. Si una
  persona mueve un bloque a las franjas de la historia, se avisa (FR-116), pero no se impide.
- **FR-126**: FR-033 de la 003 se amplía: cada guardado de la maquetación MUST dejar rastro en la
  auditoría con quién, cuándo, la versión, el formato y qué bloques cambiaron (sitio, tamaño, color
  o letra); un restablecimiento también. Un guardado repetido con lo mismo MUST NOT duplicar el
  rastro.
- **FR-127**: En una campaña archivada, la maquetación MUST verse y descargarse, pero no cambiarse
  (FR-035 de la 003).
- **FR-128**: FR-038 de la 003 («una corrección, a mano o desde el chat, conserva el diseño de su
  base») se amplía: además, una persona puede pedir el mismo texto en otro diseño, y eso es una
  versión nueva (FR-108). El diseño de cada versión sigue sin cambiar.
- **FR-129** (revisión T013 del dueño, 12/10): FR-014 de la 003 («sirve» o «no sirve») deja de verse
  en la pantalla: no hay botones ni marcas de valoración, y la pantalla MUST NOT pedirla. Las
  valoraciones ya guardadas se conservan en la base y en la auditoría. Una versión que quedó «no
  sirve» sigue sin poder ponerse en uso, pero la pantalla MUST ofrecer «Recuperarla», que la vuelve a
  marcar «sirve». «Descargar» MUST ser el botón más visible de la pantalla, con su icono, arriba a la
  derecha junto al formato (diseño tipo Canva elegido por el dueño el 12/10).
- **FR-130** (decisión del dueño, 12/10): FR-021 de la 003 («si hay foto, la foto tiene prioridad»)
  cambia: la persona MUST poder generar la imagen con IA aunque haya foto, y elegir cuál usa el flyer
  («Foto subida» o «Imagen con IA»); las dos se conservan y se puede cambiar cuando se quiera, sin
  llamar a nadie. Al generar una imagen nueva, el flyer pasa a usarla; al subir una foto, la foto. Sin
  elección guardada vale la regla de antes (la foto si la hay). La descripción de la imagen MUST
  venir rellena del evento (su nombre y la dirección de foto de la versión), y se puede editar antes
  de generar. La elección se guarda en el flyer, se audita y la usan el lienzo, las miniaturas y la
  descarga.

### Key Entities

- **Versión de flyer** (de la 003): conserva todo lo que tenía, inmutable, y suma su maquetación por
  formato.
- **Maquetación de un formato**: la versión, el formato y, por cada bloque cambiado, su sitio, su
  tamaño, sus colores, su letra y su tamaño de letra; además, el color del fondo. Lo que no se
  cambió sale del diseño. Sabe cuándo y quién la guardó por última vez.
- **Bloque**: una pieza del diseño que se puede mover (ver el glosario). Cada diseño define los
  suyos y su maquetación de partida en cada formato.
- **Rastro de maquetación**: lo que guarda la auditoría por cada guardado o restablecimiento.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-101**: Tres personas del equipo que no han usado la pantalla nueva generan, eligen una
  versión, la ponen en uso y descargan los tres formatos sin ayuda, cada una en menos de 3 minutos
  sin contar la espera de la IA.
- **SC-102**: En 1366 × 768 y en 1920 × 1080, el lienzo, las pestañas, la barra de arriba y la tira
  se ven enteros sin desplazar la página.
- **SC-103**: El 100 % de los PNG descargados tienen las medidas exactas de su formato y son
  idénticos a lo que muestra el lienzo con su maquetación.
- **SC-104**: En el 100 % de los casos, un cambio de maquetación en un formato deja los otros dos
  como estaban, no crea ninguna versión ni llama a la IA, y se ve igual al volver a abrir la
  versión.
- **SC-105**: Todo lo que se hace con el ratón en el lienzo (seleccionar, mover, cambiar el tamaño,
  restablecer, deshacer) se puede hacer también solo con el teclado.
- **SC-106**: Al arrastrar o cambiar el tamaño de un bloque, el lienzo lo sigue a 50 imágenes por
  segundo o más en el formato historia, en 1366 × 768, y el guardado no interrumpe a quien edita.
- **SC-107**: El 100 % de los bloques que quedan fuera del lienzo, tapan otro o caen en las franjas
  de la historia muestran su aviso, y ningún aviso de maquetación impide descargar.
- **SC-108**: El 100 % de los guardados y restablecimientos de maquetación aparecen en la auditoría
  con quién, cuándo, la versión y el formato.
- **SC-109**: Siguen cumpliéndose los criterios de la 003, con la excepción de SC-005 que recoge
  FR-125.

## Assumptions

- La pantalla es para el mismo equipo de hoy, con la clave del panel (FR-034 de la 003). No hay
  roles nuevos. Quién hizo cada cambio sale del nombre que la persona pone en Ajustes, como en el
  chat de la 003.
- Se trabaja en un ordenador. Por debajo de 1024 px se ve y se descarga, pero no se edita.
- «Las letras que ya carga la consola» son las que ya usan los cuatro diseños y la consola. Subir
  otras, las capas, agrupar bloques, girarlos, añadir elementos nuevos y las plantillas creadas por
  el equipo quedan fuera.
- La maquetación no es contenido: no la revisa la IA ni produce hallazgos. Lo que sí se revisa (el
  texto, los datos del evento) no cambia con ella.
- El guardado automático y «Deshacer» siguen lo que hace Canva: no hay un botón «Guardar» para la
  maquetación. Cambiar el texto sí se confirma, porque crea una versión.
- Los cuatro diseños de la 003 no cambian: su maquetación de hoy es la de partida en cada formato.
- Depende de que la 003 esté fusionada: esta spec rediseña su pantalla y enmienda FR-012.
