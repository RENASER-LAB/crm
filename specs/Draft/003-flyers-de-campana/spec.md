# Feature Specification: Flyers del evento desde la campaña

Estado: borrador

**Feature Branch**: `003-flyers-de-campana`

**Created**: 2026-10-01

**Status**: Draft (clarificada, pendiente de aprobación)

**Ampliada**: 2026-10-07, con cuatro versiones de diseño distinto en cada generación (historia 6) y
un chat para pedir cambios al agente (historia 7), a pedido del dueño. Eran tres hasta que el dueño
pasó el tercer ejemplo, el mismo día.

**Input**: User description: "Flyers del evento generados desde la campaña en el CRM. Hoy los flyers
se hacen fuera del CRM, a mano, y las fechas, horarios y sede se vuelven a escribir, así que el
flyer puede decir algo distinto de la landing y de los recordatorios de WhatsApp. Desde la
migración V18, cada campaña ya tiene sus fechas, horario de inicio y fin, sede, dirección y enlace
de Maps: esa es la única fuente de verdad. Existe una implementación de referencia madura en otro
proyecto del equipo (UHGO), y sus decisiones de diseño se adoptan como requisitos. La IA escribe
solo el contenido y una plantilla fija lo maqueta; los datos del evento salen de la campaña y nunca
los escribe la IA. No se usa un modelo de imagen para dibujar el flyer: la foto es de la marca y la
IA solo propone qué foto tomar. Tres ángulos: «El espejo», «Lo que recupera» y «El caso», que nunca
inventa un testimonio. Tres formatos: feed vertical 1080x1350, cuadrado 1080x1080 e historia
1080x1920. Foto propia en PNG, JPEG o WebP de hasta 7 MB, validada por su contenido, con encuadre.
Fondo con IA opcional, sin rostros. Cada generación es una versión, con historial, valoración y
versión en uso. Descarga en PNG. No publica en ninguna red. Toda llamada a IA queda registrada con
su costo, y un costo desconocido nunca se registra como cero. Acceso con la clave del panel, sin
roles nuevos. Fuera de alcance: publicar en Instagram o Meta, video, edición libre del diseño,
varias organizaciones, sincronizar con UHGO y generar la cara de una persona."

## Clarifications

### Session 2026-10-01

- Q: ¿Qué lleva el flyer para que la persona actúe: solo el texto del botón, el número de WhatsApp
  del bot, o un QR al enlace de WhatsApp de la campaña? → A: Cada flyer contiene lo mismo que el
  flyer de UHGO. Para actuar está el botón. La imagen no lleva número de teléfono, QR ni enlace. Si
  la información de la campaña dice dónde escribir, ese dato puede ir en el pie, nunca inventado.

### Session 2026-10-07

Ampliación pedida por el dueño con un flyer de ejemplo: fondo oscuro, acento dorado, tarjeta de
datos con iconos, nombre y rol de quien da la sesión y botón relleno.

- Q: ¿Va en una spec nueva o en esta? → A: Se amplía esta, antes del PR.
- Q: ¿Qué es «al menos tres flyers por campaña, con diseño distinto cada uno»? → A: Cada vez que
  se pide el flyer nacen tres versiones, cada una con su texto y su diseño. Son tres llamadas a la
  IA por clic.
- Q: ¿Con qué ángulo va cada una? → A: Una por ángulo: «El espejo», «Lo que recupera» y «El
  caso». Ya no se elige el ángulo antes de generar.
- Q: ¿Cuáles son los tres diseños? → A: El editorial de hoy, con el acento verde de RENASER; el
  dorado del ejemplo; y uno claro, de fondo claro con letras oscuras.
- Q: El dorado muestra el rol de quien da la sesión, los cupos y la modalidad, que el CRM no
  tiene. → A: Son campos nuevos y opcionales que llena el equipo. Si están vacíos, su fila no sale,
  y la IA nunca los escribe. La fecha y la hora salen siempre.
- Q: Si la campaña no tiene versión en uso, ¿cuál de las tres entra en uso? → A: Como hasta ahora
  (FR-013): la primera de las tres que salga sin hallazgos.
- Q: ¿Qué cambia el chat con el agente, y cómo? → A: Solo el texto. Cada petición crea una versión
  nueva, con las comprobaciones de siempre. La anterior no se pierde y la conversación queda
  guardada.
- Q: Si el chat corrige la versión en uso y sale sin hallazgos, ¿pasa a estar en uso? → A: Sí,
  como la corrección a mano (FR-015).
- Q: ¿Las tres versiones se escriben a la vez o una tras otra? → A: A la vez: tarda como una sola.
  No se ven entre sí, así que solo se avisa si dos titulares salen iguales (FR-009).
- Q: ¿Qué letra lleva el titular del diseño dorado? → A: Una serif negrita nueva, como la del
  ejemplo (Playfair Display, licencia OFL).
- Q: Al terminar de generar, ¿cómo se comparan las tres? → A: En una fila de tres miniaturas, con
  su ángulo y su diseño; al tocar una se abre grande.
- Q: El dueño pasó un segundo ejemplo, de fondo claro: ¿el diseño claro lo sigue? → A: Sí, en crema
  y terracota: titular en serif negrita marrón con la segunda mitad en terracota, la pregunta, el
  bloque del programa, una línea de datos en terracota y el botón relleno.
- Q: Los dos ejemplos destacan el nombre del programa («Sistema de Alto Rendimiento»). ¿De dónde
  sale? → A: Del nombre del evento en el CRM, tal como está: es un dato real y la IA nunca lo
  escribe. Sale en el claro y en la tarjeta del dorado.
- Q: El dueño pasó un tercer ejemplo: la foto en una columna a la izquierda y un panel negro con el
  titular en marfil y oro, el programa en una tarjeta con borde verde azulado y el botón dorado.
  ¿Qué papel tiene? → A: Es un cuarto diseño, el **retrato**, que se suma a los tres de antes. La
  foto va en color, no en blanco y negro como en el ejemplo.
- Q: Los ángulos son tres: ¿cómo se usa el cuarto diseño? → A: Cada generación crea cuatro
  versiones a la vez: las tres de antes y otra de «El espejo» en el retrato, que es el ángulo que
  encaja con el ejemplo. Son cuatro llamadas a la IA por clic, y el agente no cambia.

## Glosario

- **Campaña**: la que ya existe en el CRM, dentro de un evento. Abarca uno o varios **días**, y
  cada día tiene su fecha, hora de inicio y de fin, sede, dirección y enlace de Maps.
- **Flyer**: la pieza gráfica de una campaña para Instagram. Hay un flyer por campaña, con todas
  sus versiones.
- **Contenido**: los textos del flyer: antetítulo, titular en dos partes (la segunda en color de
  acento), bajada, pregunta, etiquetas, puntos, texto del botón, pie y nota de margen.
- **Datos del evento**: las fechas, horas y sedes que muestra el flyer. Salen siempre de los días
  de la campaña; nunca los escribe la IA ni una persona en el flyer.
- **Ángulo**: la entrada del texto. «El espejo» parte del dolor que la persona reconoce en sí
  misma; «Lo que recupera», de lo que quiere de vuelta, en concreto; «El caso», de una prueba real.
  Cada vez que se pide el flyer se escribe una versión por ángulo, y otra más de «El espejo» para
  el diseño retrato (historia 6).
- **Diseño**: la maqueta de una versión. **Editorial**: fondo casi negro y acento verde de
  RENASER, el de siempre. **Dorado**: fondo oscuro, acento dorado, tarjeta de datos con iconos,
  nombre y rol de quien da la sesión y botón relleno. **Claro**: fondo crema, titular marrón con la
  segunda mitad en terracota, el nombre del programa y botón relleno en terracota. **Retrato**: la
  foto en una columna a la izquierda y un panel casi negro con el titular en marfil y oro, el
  programa en una tarjeta con borde verde azulado y el botón dorado. Cada versión nace con su diseño
  y no lo cambia.
- **Programa**: el nombre del evento en el CRM («Sistema de Alto Rendimiento»), tal como está. Lo
  pintan los diseños dorado, claro y retrato; la IA nunca lo escribe.
- **Chat con el agente**: la conversación de una campaña en la que la persona pide cambios de texto
  sobre la versión que ve. Cada cambio aplicado es una versión nueva.
- **Dirección de foto**: lo que la IA propone fotografiar para esa versión. Es una sugerencia para
  quien toma la foto, no una imagen.
- **Foto de marca**: la foto real que sube la persona de marketing, normalmente de quien da la
  sesión.
- **Fondo sintético**: una imagen generada con IA para el fondo, sin texto, sin logos y sin rostros
  reconocibles. Es opcional.
- **Versión**: cada contenido generado o corregido, con su ángulo y su diseño. Es inmutable. Una
  sola versión por campaña está **en uso**.
  *Desde la 005*: salvo su maquetación por formato
  ([FR-124](../005-editor-flyer/spec.md#functional-requirements)).
- **Formato**: la forma del lienzo: **vertical** (1080 × 1350, feed), **cuadrado**
  (1080 × 1080) e **historia** (1080 × 1920).
- **Hallazgo**: una diferencia que el sistema detecta entre el contenido y los datos de la campaña,
  por ejemplo una fecha que la campaña no tiene.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Generar el flyer con los datos reales de la campaña (Priority: P1)

Marketing abre una campaña y pide el flyer. El sistema escribe el contenido, lo maqueta con las
fechas, horas y sede de los días de la campaña y muestra la vista previa en formato vertical. Desde
la ampliación del 07/10 nacen cuatro versiones a la vez, cada una con su ángulo y su diseño
(historia 6). Si todavía no hay foto, el flyer se compone solo con texto y ya se puede descargar.

**Why this priority**: Es la razón de la funcionalidad. Hoy el flyer se hace fuera y las fechas se
vuelven a escribir a mano, que es justo lo que prohíbe el principio V de la constitución: ninguna
pieza puede mostrar una fecha que el CRM no respalde.

**Independent Test**: En la campaña «Sistema de Alto Rendimiento · Sáb 26», con un día el sábado
26 de setiembre de 5:00 p. m. a 9:00 p. m. en Arequipa, pedir el flyer y comprobar que cada versión
muestra su contenido y, en los datos, exactamente esa fecha, esa hora y esa sede.

**Acceptance Scenarios**:

1. **Given** una campaña con un día completo (fecha, hora de inicio y sede), **When** se pide el
   flyer, **Then** aparecen las versiones (tres, historia 6), cada una con titular en dos partes,
   bajada, puntos y texto del botón, y los datos muestran la fecha, la hora y la sede tal como
   están en la campaña.
2. **Given** que el contenido escrito menciona una fecha, una hora o un lugar que la campaña no
   tiene, **When** se crea la versión, **Then** el sistema muestra el hallazgo y esa versión no se
   puede poner en uso ni descargar hasta que una persona la corrija o descarte el hallazgo con un
   motivo.
3. **Given** una campaña sin fecha, sin hora de inicio o sin sede, **When** se intenta pedir el
   flyer, **Then** el sistema no llama a la IA y dice exactamente qué le falta a la campaña.
4. **Given** el ángulo «El caso» y una campaña cuya información no contiene ningún caso
   verificable, **When** se genera, **Then** el flyer no presenta ningún testimonio ni cifra, y el
   sistema indica que no había caso y que el texto se escribió por el mecanismo.
5. **Given** un titular que no cabe en el formato, **When** se genera, **Then** el sistema lo
   acorta hasta dos veces y, si sigue sin caber, avisa de cuántas palabras sobran.
6. **Given** que la IA no está disponible, **When** se pide el flyer, **Then** aparece un aviso
   visible y se ofrece escribir el contenido a mano (historia 4). Nada falla en silencio.
7. **Given** una generación terminada, **When** se mira el costo de la campaña, **Then** esa
   generación aparece con su costo, o como «desconocido» si no se conoce, y el resumen la incluye.

---

### User Story 2 - Poner la foto de la marca y descargar los tres formatos (Priority: P1)

Marketing sube la foto real de quien da la sesión, elige el encuadre y descarga el flyer en PNG en
los tres formatos. El contenido es el mismo; solo cambia la composición, sin volver a llamar a la
IA.

**Why this priority**: Sin descarga no hay entrega. Y la foto real es lo que convierte el texto en
una pieza de marca personal: un modelo de imagen no reproduce la cara de la ponente.

**Independent Test**: Sobre la versión en uso, subir un JPEG de 3 MB, elegir encuadre a la
izquierda, descargar los tres formatos y comprobar las medidas de cada archivo y que cada uno es
idéntico a su vista previa.

**Acceptance Scenarios**:

1. **Given** una versión en uso, **When** se sube un PNG, JPEG o WebP de hasta 7 MB, **Then** la
   foto aparece a sangre, con un velo oscuro que deja leer el texto, y encuadrada según lo elegido.
2. **Given** un archivo de más de 7 MB, o uno que no es una imagen aunque tenga extensión de imagen,
   **When** se intenta subir, **Then** se rechaza con un mensaje que explica por qué y la foto
   anterior no cambia.
3. **Given** una foto subida, **When** se cambia el encuadre entre izquierda, centro y derecha,
   **Then** el flyer se recompone sin volver a subir la foto.
4. **Given** una versión, **When** se descarga en vertical, cuadrado e historia, **Then** se
   obtienen PNG de 1080 × 1350, 1080 × 1080 y 1080 × 1920, idénticos a la vista previa, sin una
   llamada nueva a la IA.
5. **Given** el formato historia, **When** se compone, **Then** ningún texto, dato ni botón cae en
   los 250 px de arriba ni en los 250 px de abajo, que tapa la interfaz de Instagram.

---

### User Story 3 - Probar ángulos y quedarse con la mejor versión (Priority: P2)

Marketing genera el flyer, y cada generación deja en el historial una versión por ángulo
(historia 6). La persona marca cada versión como «sirve» o «no sirve», con un motivo si quiere, y
elige la versión en uso. La siguiente generación no repite los titulares ya escritos para la
campaña y tiene en cuenta esas valoraciones.

**Why this priority**: Mejora el resultado y deja que el sistema aprenda del criterio del equipo,
pero una sola buena versión ya entrega valor.

**Independent Test**: Generar una vez (cuatro versiones, con los tres ángulos), valorar dos, poner en
uso la segunda y volver después a la primera, comprobando que ninguna se pierde.

**Acceptance Scenarios**:

1. **Given** una campaña con versiones, **When** se genera otra vez, **Then** las tres nuevas y las
   anteriores están en el historial, con su ángulo, su diseño, su fecha y su costo.
2. **Given** una versión, **When** se marca «no sirve» con un motivo, **Then** queda guardada la
   valoración con su fecha.
3. **Given** versiones anteriores en la campaña, **When** se genera otra, **Then** su titular no
   repite ni parafrasea ninguno de los anteriores.
4. **Given** varias versiones, **When** se elige una como en uso, **Then** es la que se muestra y
   se descarga por defecto, y es la única en uso de la campaña.

---

### User Story 4 - Corregir el texto a mano (Priority: P2)

La persona cambia una palabra del titular, la bajada o cualquier otro campo del contenido. Lo que
guarda es una versión nueva, marcada como corregida por una persona. Las mismas comprobaciones que
se aplican al texto de la IA se aplican a lo que escribe una persona.

**Why this priority**: Evita pagar otra generación para cambiar una palabra. Y es la salida cuando
la IA no está disponible, que el principio VII exige: la acción se permite con un aviso, nunca se
bloquea en silencio.

**Independent Test**: Cambiar la bajada de una versión, guardar y comprobar que existe una versión
nueva con el cambio y que la anterior sigue igual en el historial.

**Acceptance Scenarios**:

1. **Given** una versión, **When** se corrige el titular y se guarda, **Then** nace una versión
   nueva marcada como corregida por una persona y la anterior no cambia.
2. **Given** una corrección que introduce una fecha que la campaña no tiene, **When** se guarda,
   **Then** aparece el mismo hallazgo que con un texto de la IA, con el mismo bloqueo.
3. **Given** que la IA no está disponible, **When** la persona escribe todos los campos a mano,
   **Then** el flyer se compone y se descarga igual que uno generado.

---

### User Story 5 - Fondo sintético cuando aún no hay foto (Priority: P3)

Si todavía no hay foto, la persona puede pedir un fondo describiendo una escena. La descripción
viene rellenada con la dirección de foto de la versión. El fondo se pide siempre sin texto, sin
logos y sin rostros reconocibles, y se puede quitar.

**Why this priority**: Es opcional: el flyer funciona sin fondo, a texto completo, y la foto real
siempre es mejor.

**Independent Test**: Pedir un fondo con una descripción, comprobar que aparece bajo el velo, que
su costo queda registrado y que al quitarlo el flyer vuelve a texto completo.

**Acceptance Scenarios**:

1. **Given** una versión sin foto, **When** se describe una escena y se pide el fondo, **Then** la
   imagen aparece como fondo bajo el velo y su costo, o «desconocido», queda registrado.
2. **Given** un fondo puesto, **When** se quita, **Then** el flyer vuelve a componerse a texto
   completo.
3. **Given** un fondo puesto, **When** se sube una foto de marca, **Then** se muestra la foto: la
   foto real siempre tiene prioridad sobre el fondo sintético.
4. **Given** que el servicio de imágenes no está configurado, **When** se abre el flyer, **Then**
   la opción de fondo explica que no está disponible y todo lo demás funciona.

---

### User Story 6 - Cuatro versiones, cada una con su diseño (Priority: P2)

Cada vez que marketing pide el flyer nacen cuatro versiones a la vez, cada una con un diseño
distinto: el editorial de RENASER, el dorado, el claro y el retrato. Las tres primeras llevan un
ángulo cada una, y la del retrato repite «El espejo». Así compara cuatro piezas de verdad distintas
y se queda con una.

**Why this priority**: El dueño pidió al menos tres flyers por campaña, con diseño distinto cada
uno, y después pasó un tercer ejemplo, que es el cuarto diseño (07/10). Comparar las piezas a la
vez es más rápido que generarlas de una en una. A cambio, cada clic cuesta cuatro llamadas a la IA.

**Independent Test**: En una campaña con un día completo y sin versiones, pedir el flyer una vez y
comprobar que nacen cuatro versiones con los tres ángulos y los cuatro diseños, que la primera sin
hallazgos entra en uso y que el costo registra cuatro usos.

**Acceptance Scenarios**:

1. **Given** una campaña con un día completo y sin versiones, **When** se pide el flyer, **Then**
   nacen cuatro versiones: «El espejo» en el diseño editorial, «Lo que recupera» en el dorado, «El
   caso» en el claro y otra de «El espejo» en el retrato. La primera sin hallazgos, en ese orden,
   entra en uso.
2. **Given** que una de las cuatro llamadas falla, porque la IA no respondió o el texto no cumplió,
   **When** termina la generación, **Then** se guardan las que salieron, y un aviso dice cuál faltó,
   con su ángulo y su diseño, y que se puede reintentar o escribir a mano.
3. **Given** el diseño dorado y una campaña con el rol de quien da la sesión, los cupos y la
   modalidad escritos, **When** se compone, **Then** la tarjeta los muestra. Si alguno está vacío,
   su fila no sale. La fecha, la hora y la sede salen siempre.
4. **Given** que la generación terminó, **When** se mira la pantalla, **Then** las cuatro nuevas se
   ven en una fila de miniaturas con su ángulo y su diseño, y al tocar una se abre grande, sin
   llamar a la IA.
5. **Given** cualquiera de los cuatro diseños, **When** se cambia de formato o se descarga, **Then**
   se cumple lo mismo que hoy: las medidas, las zonas libres de historia, la letra incrustada y
   ningún dato de contacto.
6. **Given** la misma petición repetida (un doble clic), **When** llega otra vez, **Then** no nacen
   otras cuatro versiones ni se cobra de nuevo.
7. **Given** las versiones anteriores a esta ampliación, **When** se abren, **Then** se ven en el
   diseño editorial, el único que había.

---

### User Story 7 - Pedir cambios al agente por chat (Priority: P2)

Si una versión no convence, la persona escribe en un chat junto al flyer lo que quiere cambiar:
«haz el titular más corto», «menos formal». El agente aplica el cambio sobre la versión que se ve y
crea una versión nueva, con el mismo ángulo y diseño, que pasa las mismas comprobaciones que
cualquier texto. La conversación queda guardada.

**Why this priority**: Corregir a mano exige escribir el cambio uno mismo. Pedirlo en palabras es
más rápido, y sale más barato que generar las cuatro de nuevo.

**Independent Test**: Sobre una versión, pedir por chat «el titular más corto» y comprobar que nace
una versión nueva con el cambio, el mismo ángulo y el mismo diseño; que la anterior sigue igual; y
que la conversación y el costo quedan registrados.

**Acceptance Scenarios**:

1. **Given** una versión abierta, **When** se pide un cambio de texto por chat, **Then** el agente
   responde, nace una versión nueva con el cambio, con el ángulo y el diseño de la anterior, y la
   vista previa la enseña.
2. **Given** una petición que el flyer no permite (otra fecha, un teléfono, un enlace, una cifra
   que no está en la información de la campaña), **When** se envía, **Then** el agente explica por
   qué no puede y no crea ninguna versión.
3. **Given** que el cambio deja en el texto una fecha que la campaña no tiene, **When** nace la
   versión, **Then** sale con su hallazgo y el mismo bloqueo que cualquier otra.
4. **Given** la versión en uso, **When** el cambio sale sin hallazgos, **Then** la versión nueva
   pasa a estar en uso, como con la corrección a mano.
5. **Given** que la IA no está disponible, **When** se envía un mensaje, **Then** un aviso visible
   lo dice y ofrece corregir a mano. El mensaje no se pierde.
6. **Given** una conversación, **When** se vuelve a abrir el flyer, **Then** se ven los mensajes
   con su fecha y la versión que creó cada uno.
7. **Given** una campaña archivada, **When** se abre el flyer, **Then** el chat se puede leer, pero
   no se puede escribir.

---

### Edge Cases

- **Campaña de varios días.** Por defecto el flyer anuncia todos los días de la campaña, con la
  hora de inicio y la sede una sola vez si son las mismas. Si los días tienen sedes u horas de
  inicio distintas, o no caben en el ancho del formato, no caben en las tres filas de datos: el
  sistema lo avisa, la vista previa enseña todo para que se vea por qué, propone limitar los días
  y no deja descargar hasta hacerlo (entrevista de T013, 06/10). La persona puede limitar el flyer
  a algunos de los días.
- **La campaña cambia después.** El flyer se compone siempre con los datos vigentes de la campaña.
  Si una fecha, hora o sede cambió después de descargar una versión, el sistema lo avisa al abrir
  el flyer, porque la pieza descargada ya no coincide.
- **Todos los días ya pasaron.** Se puede abrir y descargar, con un aviso visible de que la
  campaña ya pasó.
- **Campaña archivada.** Sus flyers se pueden ver y descargar, pero no generar ni cambiar.
- **Sede o dirección muy largas.** El flyer muestra la sede; la dirección aparece solo en los
  formatos donde cabe. El enlace de Maps nunca se imprime: es una imagen.
- **La tipografía no ha cargado.** La descarga espera a que esté disponible o avisa. Nunca se
  descarga con una letra distinta de la de la vista previa, porque el titular cambiaría de ancho.
- **Doble clic en «generar».** Una misma petición repetida no crea versiones de más ni cobra dos veces.
- **Dos pestañas a la vez.** Si se genera en dos pestañas sobre la misma campaña, se guardan las
  dos versiones; queda en uso la última que se eligió.
- **Costo desconocido.** Se registra como desconocido. El resumen de la campaña muestra la suma de
  lo conocido y cuántos usos no tienen costo.
- **Una de las cuatro versiones no sale.** Se guardan las que salieron y se avisa de cuál faltó. Cada
  llamada que llegó a la IA cuenta como un uso, haya dado texto o no.
- **Un mensaje de chat que no pide un cambio** («¿qué te parece?»). El agente responde sin crear
  versión.
- **Dos mensajes seguidos.** Mientras el agente trabaja en uno, no se puede enviar otro.

## Requirements *(mandatory)*

### Functional Requirements

**Generación del contenido**

- **FR-001**: Desde una campaña, la persona MUST poder pedir el flyer. Cada petición MUST crear cuatro
  versiones: una por ángulo («El espejo», «Lo que recupera» y «El caso») y otra de «El espejo» en el
  retrato, cada una en su diseño (FR-038). Ya no se elige el ángulo antes de generar (entrevista del 07/10).
- **FR-002**: La IA MUST escribir solo el contenido y una dirección de foto, con estos límites, que
  son los del flyer de UHGO:

  | Campo | Qué es | Límite |
  |---|---|---|
  | Antetítulo | Qué tipo de cosa es («SESIÓN PRIVADA») | 2 o 3 palabras |
  | Titular | Primera mitad: el problema o el deseo, nunca el formato del evento | 45 caracteres |
  | Titular de acento | Segunda mitad, en otro color; con la primera se lee como una sola frase | 45 caracteres |
  | Bajada | Qué es y para quién, en una línea | 100 caracteres |
  | Pregunta (opcional) | Una pregunta corta, en segunda persona | 70 caracteres |
  | Etiquetas (opcionales) | Palabras sueltas del riel lateral («MENTE», «EMOCIÓN») | 4 palabras |
  | Puntos | Qué se lleva quien va, concreto y sin adjetivos | 2 frases de 46 caracteres |
  | Botón | La acción, en imperativo o como acceso («RESERVA TU LUGAR») | 30 caracteres |
  | Pie (opcional) | Una condición o dato práctico: cupos reales, dónde escribir | 60 caracteres |
  | Nota de margen (opcional) | Algo que el titular no dice | 3 a 5 palabras |
  | Dirección de foto | Qué foto tomar: qué se ve, dónde, qué hace la persona y con qué expresión | — |

  Un campo opcional se omite cuando quitarlo no hace perder el mensaje.
- **FR-003**: Las fechas, horas y sedes del flyer MUST salir exclusivamente de los días de la
  campaña. La IA nunca las escribe.
- **FR-004**: Antes de llamar a la IA, el sistema MUST comprobar que la campaña tiene al menos un
  día con fecha, hora de inicio y sede. Si falta algo, no llama a la IA y dice exactamente qué
  falta.
- **FR-005**: La IA MUST escribir solo a partir de los datos de la campaña y de la información del
  evento que el equipo ya mantiene para el bot («Lo que el bot sabe»).
- **FR-006**: El ángulo «El caso» MUST NOT presentar ningún testimonio, cifra ni caso que no esté
  en esa información. Si no hay ninguno, el sistema lo indica y el texto se escribe por el
  mecanismo.
- **FR-007**: El contenido MUST estar en castellano de Perú, con el trato de la marca, y sin
  anglicismos que tengan palabra en español.
- **FR-036**: El contenido MUST seguir la voz del flyer de UHGO: una pieza, una idea, que se
  entiende en uno o dos segundos desde un teléfono. Nunca inventa fechas, precios, lugares,
  nombres, promociones, cifras, teléfonos, testimonios, beneficios ni certificaciones, y nunca
  presenta una inferencia como un hecho. No usa urgencia falsa, promesas mágicas, frases
  grandilocuentes, signos de exclamación ni clichés visuales, y nunca menciona la inteligencia
  artificial.
- **FR-037**: La dirección de foto MUST describir una foto que se pueda tomar con un celular. Nunca
  propone una foto imposible, un montaje ni un cliché (billetes, cerebros, cadenas, autos de lujo).
- **FR-008**: Si el titular no cabe en el formato, el sistema MUST acortarlo hasta dos veces y, si
  sigue sin caber, avisar de cuántas palabras sobran. Esos dos intentos se comparten con las
  correcciones que pidan las barreras del agente (entrevista de T020). El techo es de 8 palabras para el titular
  entero (las dos mitades juntas): el del formato cuadrado, el más estrecho, para que quepa en los
  tres (entrevista de T027, 06/10).
- **FR-009**: Una nueva generación para la misma campaña MUST NOT repetir ni parafrasear los
  titulares ya escritos para ella. Las cuatro versiones de una generación se piden a la vez y no se
  ven entre sí (entrevista del 07/10). A las tres primeras las separa su ángulo; la del retrato
  repite «El espejo», así que puede parecerse a la editorial. Si dos salen con el mismo titular, sin
  contar mayúsculas, tildes ni signos, el sistema MUST avisarlo. Las versiones
  marcadas «no sirve», con su motivo, MUST llegar a la siguiente generación como ejemplo de lo que
  no hay que repetir.

**Comprobación contra la campaña**

- **FR-010**: El sistema MUST revisar cada versión, la escriba la IA o una persona, y mostrar como
  hallazgo cualquier fecha, hora o lugar que no coincida con los días de la campaña, y cualquier
  dato de contacto que la imagen no puede llevar (FR-029). Si cambian los días anunciados, todas
  las versiones MUST revisarse de nuevo: los hallazgos que dejan de aplicar se cierran solos, y los
  que descartó una persona se respetan (entrevista de T032, 06/10). Al descargar, la versión MUST
  revisarse con los días de ese momento, porque cambian también sin tocar el flyer (entrevista de
  T033, 06/10).
- **FR-011**: Una versión con un hallazgo abierto MUST NOT poder ponerse en uso ni descargarse
  hasta que una persona la corrija o descarte el hallazgo con un motivo. El descarte queda
  registrado con quién, cuándo y por qué.

**Versiones**

- **FR-012**: Cada versión MUST ser nueva e inmutable, con su ángulo, su diseño, su contenido, su
  dirección de foto, su origen (IA o persona; si es de la IA, si salió de una generación o del
  chat), su fecha y su costo. Son versiones nuevas cada una de las cuatro de una generación, cada
  corrección a mano y cada cambio aplicado desde el chat.
  *Cambiado por la 005*: la maquetación de cada formato es lo único que se cambia sobre la misma
  versión ([FR-124](../005-editor-flyer/spec.md#functional-requirements)).
- **FR-013**: Cada campaña MUST tener como máximo una versión en uso, y la persona MUST poder
  cambiarla a cualquier otra versión. Mientras no haya ninguna en uso, la primera versión de la
  campaña entra en uso sola en cuanto no tiene hallazgos abiertos: al generarse sin ellos o al
  descartarse el último (entrevistas de T027 y T028, 06/10). De las cuatro de una generación, es la
  primera sin hallazgos en el orden de FR-038 (entrevista del 07/10).
- **FR-014**: La persona MUST poder valorar cada versión como «sirve» o «no sirve», con un motivo
  opcional, y cambiar de opinión. Una versión «no sirve» MUST NOT ponerse en uso, y marcar «no
  sirve» la que está en uso la saca de uso (entrevista de T037, 06/10).
  *Cambiado por la 005*: la pantalla ya no muestra ni pide la valoración; las guardadas se
  conservan, y una versión «no sirve» ofrece «Recuperarla»
  ([FR-129](../005-editor-flyer/spec.md#functional-requirements)).
- **FR-015**: La persona MUST poder corregir a mano cualquier campo del contenido. Lo corregido se
  guarda como versión nueva, marcada como corregida por una persona. Si corrige la versión en uso y
  la corrección sale sin hallazgos, la corrección pasa a estar en uso (entrevista de T040, 06/10).
- **FR-016**: Si la IA no está disponible, el sistema MUST mostrar un aviso visible y permitir
  escribir el contenido a mano. Nunca falla en silencio.

**Imagen**

- **FR-017**: La persona MUST poder subir una foto en PNG, JPEG o WebP de hasta 7 MB. El sistema
  MUST validar el tipo por el contenido del archivo, no por su extensión, y rechazar lo demás
  explicando por qué.
- **FR-018**: La persona MUST poder elegir el encuadre de la foto (izquierda, centro o derecha) y
  cambiarlo sin volver a subirla.
- **FR-019**: Sin foto y sin fondo, el flyer MUST componerse a texto completo y poder descargarse.
- **FR-020**: La persona MUST poder pedir un fondo sintético a partir de una descripción, que viene
  rellenada con la dirección de foto. El fondo se pide siempre sin texto, sin logos y sin rostros
  reconocibles, y se puede quitar.
- **FR-021**: Si hay foto, la foto MUST tener prioridad sobre el fondo sintético.
  *Cambiado por la 005*: la persona elige «Foto subida» o «Imagen con IA»; las dos se conservan, y
  esta regla vale solo sin elección guardada ([FR-130](../005-editor-flyer/spec.md#functional-requirements)).
- **FR-022**: Si el servicio de imágenes no está configurado, la opción de fondo MUST decirlo, y el
  resto del flyer MUST funcionar igual.
- **FR-023**: Las fotos y los fondos MUST ser privados: solo los ve el equipo del panel y nunca son
  accesibles por un enlace público.

**Formatos y descarga**

- **FR-024**: El flyer MUST componerse en tres formatos: vertical de 1080 × 1350, cuadrado de
  1080 × 1080 e historia de 1080 × 1920. En historia, ningún texto, dato ni botón cae en los
  250 px de arriba ni en los 250 px de abajo, que tapa la interfaz de Instagram.
  *Desde la 005*: vale para la maquetación del diseño; si una persona mueve un bloque a esas
  franjas, se avisa pero no se impide ([FR-125](../005-editor-flyer/spec.md#functional-requirements)).
- **FR-025**: La persona MUST poder descargar cada formato en PNG desde la misma versión, sin una
  llamada nueva a la IA, idéntico a su vista previa y con la misma tipografía.
- **FR-026**: Las fechas y horas MUST mostrarse en castellano y con el mismo formato que el resto
  de lo que lee la gente («sábado 26 de setiembre», «5:00 p. m.»), en la zona horaria del evento.
- **FR-027**: En una campaña de varios días, el flyer MUST anunciar por defecto todos los días, con
  la sede una sola vez si es la misma. «Todos los días» son los que aún no terminaron; si ya
  terminaron todos, se muestran todos con el aviso de campaña pasada (entrevista de T032, 06/10).
  La persona MUST poder limitarlo a algunos días, y esos se respetan tal cual. Si los días
  anunciados tienen sedes u horas de inicio distintas, o no caben en el ancho del formato, el
  sistema MUST avisarlo y enseñarlo todo en la vista previa, y MUST NOT dejar descargar hasta que
  se limiten (entrevista de T013, 06/10).
- **FR-028**: El flyer MUST componerse siempre con los datos vigentes de la campaña. Si cambiaron
  después de descargar una versión, el sistema MUST avisarlo al abrir el flyer. Cuentan todos los
  datos que pinta la imagen: las fechas, horas y sedes, el nombre de quien da la sesión y los datos
  de FR-039 (ampliación del 07/10, R16).
- **FR-029**: Cada flyer MUST contener los elementos de su diseño, y ninguno más: el contenido de
  FR-002; como máximo tres datos del evento (fecha, hora y sede); el bloque de marca, con el nombre
  de la marca, su firma y, si lo hay, el nombre de quien da la sesión; en los diseños dorado, claro
  y retrato, el nombre del programa, que es el del evento en el CRM; y, de los datos de FR-039 que
  el equipo haya escrito, los que pinta su diseño: el dorado, los tres; el claro y el retrato, la
  modalidad y los cupos. El editorial lleva los mismos elementos que el flyer de UHGO
  (ampliación del 07/10). La
  sede sale una sola vez, en su fila de datos, y no también bajo la marca (entrevista de T017,
  07/10). Para actuar está el botón: la imagen MUST NOT llevar número de teléfono, QR, enlace,
  correo ni @usuario (entrevista de T025, 06/10). El pie puede decir por qué canal escribir
  («Escríbenos por WhatsApp»), pero nunca el dato de contacto (análisis del 06/10). El nombre de
  quien da la sesión tampoco puede llevarlo, porque también se pinta en la imagen (T032).
- **FR-030**: El sistema MUST NOT publicar el flyer en ninguna red. El flyer se queda en el CRM.

**Diseños**

- **FR-038**: El flyer MUST componerse en cuatro diseños fijos, iguales para todas las campañas:
  - **editorial**: fondo casi negro y acento verde de RENASER, el de siempre;
  - **dorado**: fondo oscuro, acento dorado, una tarjeta con iconos para los datos, el nombre y el
    rol de quien da la sesión, y un botón relleno, como el ejemplo que pasó el dueño el 07/10;
  - **claro**: como el segundo ejemplo del dueño (07/10): fondo crema, titular en serif negrita
    marrón con la segunda mitad en terracota, la pregunta, el bloque del programa, una línea de
    datos en terracota y el botón relleno en terracota;
  - **retrato**: como el tercer ejemplo del dueño (07/10): la foto en color en una columna a la
    izquierda y, a la derecha, un panel casi negro con la marca arriba, el titular en serif negrita
    marfil con la segunda mitad en oro, la bajada, el programa en una tarjeta con borde verde
    azulado, una línea de datos y el botón relleno en oro. Sin foto, el panel ocupa todo el ancho.

  En cada generación, «El espejo» va en el editorial, «Lo que recupera» en el dorado, «El caso» en
  el claro y otra de «El espejo» en el retrato. Una versión escrita a mano desde cero toma el diseño
  de su ángulo: «El espejo», el editorial. Una corrección, a mano o desde el chat, conserva el
  diseño de su base. Las versiones anteriores a esta ampliación son editoriales. Los cuatro diseños
  MUST cumplir FR-024 a FR-029 y SC-004 y SC-005.
  *Ampliado por la 005*: además se puede pedir el mismo texto en otro diseño, que es una versión
  nueva; el diseño de cada versión sigue sin cambiar
  ([FR-128](../005-editor-flyer/spec.md#functional-requirements)).
- **FR-039**: La persona MUST poder escribir en el flyer de la campaña tres datos opcionales: el rol
  de quien da la sesión (hasta 60 caracteres), los cupos (un número entero mayor que cero) y la
  modalidad (presencial o virtual). Si están vacíos, su fila no sale. La IA MUST NOT escribirlos ni
  inventarlos, y el rol MUST NOT llevar datos de contacto (FR-029).

**Chat con el agente**

- **FR-040**: Junto al flyer MUST haber un chat con el agente para pedir cambios de texto sobre la
  versión que se ve. Cada petición que el agente puede aplicar MUST crear una versión nueva
  (FR-012), con el ángulo y el diseño de su base, y pasar las mismas comprobaciones que cualquier
  texto (FR-002, FR-008, FR-010, FR-011 y FR-036). Si la base estaba en uso y la versión nueva sale
  sin hallazgos, pasa a estar en uso, como con FR-015 (entrevista del 07/10).
- **FR-041**: El chat MUST cambiar solo el contenido y la dirección de foto. No cambia fechas,
  horas, sedes, diseño, foto ni los datos de FR-039. Si la petición pide algo que el flyer no
  permite, el agente MUST explicar por qué y no crear ninguna versión. Si el mensaje no pide un
  cambio, responde sin crear versión.
- **FR-042**: La conversación MUST quedar guardada por campaña: cada mensaje con su fecha, quién lo
  escribió (la persona o el agente) y la versión que creó, si creó una. Si la IA no está
  disponible, el chat MUST decirlo y ofrecer corregir a mano (FR-016), sin perder el mensaje. En
  una campaña archivada el chat se lee, pero no se escribe (FR-035).

**Costo, auditoría y acceso**

- **FR-031**: Cada uso de IA, de texto o de imagen, MUST quedar registrado con su campaña, su tipo,
  su fecha y su costo: también cada una de las cuatro llamadas de una generación y cada mensaje del
  chat que llegó a la IA. Un costo desconocido MUST registrarse como desconocido, nunca como cero. Una
  llamada que llegó a la IA y no dio un texto válido, porque se agotó el tiempo, falló a medias o
  no cumplió los límites, también es un uso; solo no lo es cuando ni siquiera se pudo conectar
  (análisis del 06/10).
- **FR-032**: La campaña MUST mostrar el costo de IA de sus flyers: la suma de lo conocido y
  cuántos usos no tienen costo.
- **FR-033**: Cada operación sobre el flyer —generar, corregir, pedir un cambio por chat, valorar,
  poner en uso, subir foto, pedir o quitar fondo, escribir los datos de FR-039, descartar un
  hallazgo— MUST dejar rastro en la auditoría. Repetir la misma
  petición MUST NOT duplicar el resultado.
  *Ampliado por la 005*: también cada guardado de la maquetación, con la versión, el formato y los
  bloques cambiados, sin duplicar un guardado repetido
  ([FR-126](../005-editor-flyer/spec.md#functional-requirements)).
- **FR-034**: Al flyer MUST acceder el mismo equipo que hoy gestiona campañas con la clave del
  panel. No hay roles nuevos.
- **FR-035**: En una campaña archivada, el flyer MUST poder verse y descargarse, pero no generarse
  ni cambiarse.
  *Desde la 005*: también la maquetación se ve y se descarga, pero no se cambia
  ([FR-127](../005-editor-flyer/spec.md#functional-requirements)).

### Key Entities

- **Flyer de campaña**: el conjunto de versiones de una campaña. Sabe qué versión está en uso, qué
  días de la campaña anuncia y, si se escribieron, el rol de quien da la sesión, los cupos y la
  modalidad (FR-039).
- **Versión de flyer**: ángulo, diseño, contenido, dirección de foto, origen (IA de una generación,
  IA del chat o persona), valoración («sirve» o «no sirve» y motivo), hallazgos y fecha. Es
  inmutable.
- **Mensaje del chat**: campaña, quién lo escribió (la persona o el agente), texto, fecha, la
  versión sobre la que se pidió y la versión que creó, si creó una.
- **Hallazgo**: una diferencia entre el contenido y los datos de la campaña. Está abierto,
  corregido o descartado con un motivo.
- **Foto de marca**: el archivo que sube la persona, con su tipo, su tamaño y su encuadre.
- **Fondo sintético**: la descripción de la escena y la imagen que resultó.
- **Uso de IA**: tipo (texto o imagen), campaña, fecha y costo, o «desconocido».
- **Campaña y día del evento** (ya existen): fecha, hora de inicio y de fin, sede, dirección y
  enlace de Maps de cada día.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Con la foto a mano, una persona de marketing obtiene un flyer descargable de una
  campaña en menos de 5 minutos desde que abre la campaña.
- **SC-002**: En el 100 % de los flyers descargados, las fechas, horas y sedes coinciden con las de
  la campaña en el momento de la descarga.
- **SC-003**: En una muestra de al menos 20 generaciones con el ángulo «El caso», ninguna presenta
  un testimonio o una cifra que no esté en la información de la campaña.
- **SC-004**: El 100 % de las descargas tienen las medidas exactas de su formato y son idénticas a
  su vista previa.
- **SC-005**: En el formato historia, ningún elemento necesario para entender el flyer queda en los
  250 px de arriba ni en los 250 px de abajo.
- **SC-006**: El 100 % de los usos de IA aparecen en el registro de costo, y ninguno con costo
  desconocido aparece como cero.
- **SC-007**: Cambiar de formato o de versión no requiere una llamada a la IA y la persona ve el
  resultado en menos de 2 segundos.
- **SC-008**: Al menos 9 de cada 10 flyers que el equipo usa en sus campañas se hacen en el CRM,
  sin rehacerlos en otra herramienta. Hoy se hacen todos fuera.
- **SC-009**: Volver a generar nunca pierde una versión anterior: el 100 % de las versiones siguen
  en el historial.
- **SC-010**: El 100 % de los flyers respetan los límites de cada campo y ninguno lleva en la
  imagen un número de teléfono, un QR, un enlace, un correo ni un @usuario.
- **SC-011**: El 100 % de las generaciones que llegan a la IA dejan cuatro versiones, con los tres
  ángulos y cuatro diseños distintos, o avisan de cuál faltó.
- **SC-012**: En una muestra de al menos 20 cambios pedidos por chat, el 100 % de las versiones
  creadas conservan el ángulo y el diseño de su base y cumplen FR-002 y FR-029, y al menos 8 de cada
  10 aplican el cambio pedido, según la persona que lo pidió.

## Assumptions

- Hay **un flyer por campaña**, con sus versiones. No hace falta uno por variante: las variantes son
  landings, y el flyer anuncia la campaña.
- La identidad visual del flyer es fija: los cuatro diseños de FR-038 son los mismos para todas las
  campañas. El editorial es el de RENASER, con fondo casi negro y acento verde, como sus landings.
  Elegir colores por campaña queda fuera.
- Generar cuesta cuatro llamadas a la IA por clic, una por versión (entrevistas del 07/10). Cada
  cambio pedido por chat cuesta una llamada más.
- El rol de quien da la sesión, los cupos y la modalidad no existen hoy en el CRM: se escriben en el
  flyer, como el nombre de quien da la sesión.
- El nombre del programa es el nombre del evento en el CRM. Si el equipo quiere enseñar otro, lo
  cambia en el evento.
- El CRM no tiene hoy un campo para el nombre de quien da la sesión. Si el flyer lo muestra, se
  escribe en el flyer.
- El nombre y la firma de la marca se configuran una sola vez, para RENASER.
- El trato es el de las landings de RENASER, que tutean.
- El texto lo escribe el mismo servicio de IA que el CRM ya usa. El fondo sintético necesita un
  servicio de imágenes que el CRM hoy no tiene: es opcional y puede quedar apagado.
- El CRM no registra hoy el costo de la IA. Esta funcionalidad empieza ese registro, para los
  flyers.
- La consola entra con un único usuario compartido, así que en la auditoría «quién» es ese usuario
  hasta que haya usuarios de verdad.
- La referencia es el módulo de flyers de UHGO, otro proyecto del equipo: se adoptan su
  composición y sus decisiones de diseño. No hay sincronización con UHGO.
- Quedan fuera: publicar en Instagram o Meta, video, editar el diseño arrastrando elementos, varias
  organizaciones, sincronizar con UHGO, generar la cara de una persona, cambiar la identidad visual
  por campaña, cambiar el diseño, la foto o los datos desde el chat, y preparar el flyer para
  imprenta.
