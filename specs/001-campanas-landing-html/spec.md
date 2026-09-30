# Feature Specification: Campañas con landing HTML por evento

**Feature Branch**: `001-campanas-landing-html`

**Created**: 2026-09-30

**Status**: Draft

**Input**: User description: "Campañas con landing HTML por evento. Un evento del CRM puede tener N
campañas; cada campaña guarda un HTML que se sube, se versiona, se reutiliza, se previsualiza en
escritorio y móvil y se publica en una URL pública con el registro al CRM ya conectado. Un agente
revisa el HTML contra el evento, detecta incongruencias de fecha y bloquea la publicación hasta que
se corrijan o se descarten con motivo. Cada registro queda atribuido a su campaña y el bot la
reconoce sin cambiar el texto contrato. El HTML vive en almacenamiento de archivos y el CRM guarda
los metadatos."

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Subir el HTML de una campaña y verlo en escritorio y móvil (Priority: P1)

Marketing abre un evento en la consola, crea una campaña (por ejemplo, «Meta · Público frío · A»)
y sube el HTML que entregó diseño. La consola muestra la landing tal como la verá la gente, en
tamaño escritorio y en tamaño móvil, sin salir de la pantalla. Si diseño manda una versión nueva,
marketing la sube sobre la misma campaña y el historial de versiones queda a la vista. También
puede crear una campaña nueva partiendo del HTML de otra.

**Why this priority**: Hoy el HTML vive en una carpeta del repo y solo lo puede preparar alguien
técnico (`npm run landing`). Que el HTML quede guardado por campaña y se pueda ver es la base de
todo lo demás.

**Independent Test**: Crear una campaña en un evento, subir `RENASER_WEEK_V8_Hero_Final.html`,
ver ambas vistas previas, subir una segunda versión y comprobar que las dos figuran en el
historial y que la vigente es la segunda.

**Acceptance Scenarios**:

1. **Given** un evento existente, **When** marketing crea una campaña con nombre y sube un HTML
   válido, **Then** la campaña aparece en el evento en estado Borrador con la versión 1 y la
   vista previa carga en escritorio (1280 px) y en móvil (390 px).
2. **Given** una campaña con la versión 1, **When** se sube otro HTML, **Then** se crea la
   versión 2, la vista previa muestra la 2 y la 1 sigue disponible en el historial.
3. **Given** una campaña A con HTML, **When** marketing elige «Duplicar» y la asigna al mismo
   evento o a otro, **Then** nace una campaña B en Borrador con una copia del HTML vigente de A
   como versión 1. A no cambia.
4. **Given** un archivo que no es HTML o que supera el tamaño máximo, **When** se intenta
   subir, **Then** se rechaza con un mensaje claro y la campaña no cambia.
5. **Given** que se sube el mismo archivo dos veces seguidas, **When** llega la segunda subida,
   **Then** no se crea otra versión: se informa que ese HTML ya es la versión vigente.

---

### User Story 2 - Revisión del agente: incongruencias que bloquean la publicación (Priority: P1)

Al subir cada versión, un agente la compara con el evento del CRM y lista lo que no cuadra: un día
de la semana que no corresponde a la fecha («Jueves 18» cuando el 18 es viernes), una fecha que no
es un día del evento, el mes o el año equivocados, una hora de inicio distinta o una sede distinta.
Por cada hallazgo muestra el texto exacto del HTML, qué dice el CRM y la corrección que propone.
Mientras quede algún hallazgo sin resolver, la campaña no se puede publicar.

**Why this priority**: El 26/09 ya circuló una landing con fechas incongruentes. Cada error de
fecha que sale en un anuncio se traduce en gente que llega el día equivocado y en soporte manual.

**Independent Test**: Subir `RENASER_WEEK_VERDE_INCONGRUENCIA_V2.html` en un evento cuyos días no
coinciden con lo que dice el HTML. El agente tiene que listar cada incongruencia y el botón
Publicar tiene que quedar deshabilitado. Descartar cada hallazgo con un motivo habilita el botón.

**Acceptance Scenarios**:

1. **Given** una versión cuyo HTML dice «Jueves 18» y el evento tiene un día el 2026-09-18
   (viernes), **When** termina la revisión, **Then** aparece un hallazgo de tipo «día de la semana
   no corresponde» con el texto «Jueves 18» y la corrección «Viernes 18», y la campaña queda en
   estado «Con hallazgos».
2. **Given** una versión sin incongruencias, **When** termina la revisión, **Then** la campaña
   queda «Lista para publicar».
3. **Given** una campaña con hallazgos abiertos, **When** alguien descarta un hallazgo, **Then**
   el sistema exige un motivo y deja en la auditoría quién lo descartó, cuándo y por qué.
4. **Given** una campaña con hallazgos, **When** se sube una versión corregida, **Then** se revisa
   la nueva versión desde cero y los hallazgos de la anterior quedan como historial.
5. **Given** que el agente no responde o falla, **When** se sube una versión, **Then** la revisión
   queda «No disponible», se ven las comprobaciones deterministas (día de la semana contra fecha,
   fechas fuera del evento) y la publicación exige que una persona confirme de forma explícita
   que revisó las fechas, con rastro en la auditoría.
6. **Given** que cambian las fechas u horas del evento después de una revisión, **When** alguien
   abre la campaña, **Then** la revisión aparece como desactualizada y se puede relanzar. Publicar
   exige una revisión hecha contra los datos vigentes del evento.

---

### User Story 3 - Publicar: URL pública con el registro conectado (Priority: P1)

Con la campaña lista, marketing pulsa Publicar. El sistema detecta el formulario y el selector de
día del HTML, propone a qué día del evento corresponde cada opción (marketing lo confirma o lo
corrige) y devuelve la URL pública de la campaña, lista para pegar en el anuncio de Meta. Al
entrar en esa URL, desde el móvil o desde el ordenador, la persona ve la landing y, al enviar el
formulario, queda registrada en el CRM con el mismo registro que ya funciona en producción:
consentimiento, QR y enlace a WhatsApp.

**Why this priority**: Es lo que convierte la campaña en registros. Sin esto, el HTML guardado no
sirve para nada.

**Independent Test**: Publicar una campaña, abrir la URL en un móvil, registrarse con un número de
prueba y comprobar que el asistente aparece en el evento, atribuido a esa campaña y con sus UTM.

**Acceptance Scenarios**:

1. **Given** una campaña lista, **When** se publica, **Then** la consola muestra la URL pública
   (con un botón para copiarla y un ejemplo con UTM), el endpoint de registro vinculado y el
   mapeo de opción a día.
2. **Given** una campaña publicada, **When** alguien abre la URL, **Then** ve la versión
   publicada, adaptada a su pantalla, y el formulario registra en el CRM sin configuración manual.
3. **Given** una campaña publicada con la versión 2, **When** se sube una versión 3, **Then** la
   URL pública sigue sirviendo la 2 hasta que la 3 se revise y se publique.
4. **Given** que el HTML no tiene formulario o tiene una opción de día que no corresponde a ningún
   día del evento, **When** se intenta publicar, **Then** el mapeo lo señala y no deja publicar
   hasta que se asigne o se quite esa opción.
5. **Given** una campaña pausada o archivada, **When** alguien abre la URL, **Then** ve una página
   neutra que dice que el registro de esa campaña no está disponible, sin error técnico.
6. **Given** el HTML de diseño con un formulario propio que ya envía a otro sitio (por ejemplo, a
   una hoja de Google), **When** se publica, **Then** el envío al CRM sustituye al original y el
   HTML guardado no cambia.

---

### User Story 4 - Atribución a la campaña, también en el bot (Priority: P2)

Cada persona que se registra desde una campaña queda vinculada a ella, además de a sus UTM. Cuando
esa persona escribe al bot «Hola, quiero mi entrada (<slug>)», el bot sabe de qué campaña vino y
lo registra en la conversación y en la ficha. La consola muestra por campaña: visitas, registros,
pidió la entrada, confirmados y asistieron.

**Why this priority**: Permite saber qué anuncio trae gente que de verdad asiste. Depende de que
las historias 1 a 3 estén en marcha.

**Independent Test**: Registrarse desde dos campañas distintas del mismo evento con dos números,
pedir la entrada por WhatsApp desde ambos y comprobar que cada ficha y cada conversación indican su
campaña y que los contadores por campaña cuadran.

**Acceptance Scenarios**:

1. **Given** un registro hecho desde la campaña A, **When** se abre la ficha del contacto,
   **Then** aparece «Campaña: A», la versión de la landing y las UTM.
2. **Given** esa persona escribe el texto contrato al bot, **When** el bot entrega la entrada,
   **Then** la conversación queda anotada con la campaña A, sin que el texto haya cambiado.
3. **Given** una persona registrada por dos campañas del mismo evento, **When** se cuenta, **Then**
   el registro sigue siendo uno (idempotencia por teléfono y evento) y se atribuye a la primera
   campaña; la segunda queda como un toque adicional.
4. **Given** una campaña con visitas y registros, **When** se abre su tablero, **Then** se ve el
   embudo visitas → registros → pidió entrada → confirmados → asistieron, y cuadra con una
   consulta hecha a mano.

---

### Edge Cases

- Un HTML de 900 KB con imágenes en base64 tiene que subirse, previsualizarse y servirse sin
  recortes. El límite de tamaño está en 5 MB.
- Un HTML con fechas escritas de varias formas («SÁB. 19», «19/09», «sábado 19 de septiembre»,
  «19 SEP»): todas cuentan para la revisión.
- Un HTML que menciona fechas que no son del evento a propósito (por ejemplo, «inscripciones hasta
  el 15»): el agente lo informa como hallazgo de menor severidad y se puede descartar con motivo.
- Un HTML con scripts propios: en la consola no puede leer la sesión ni la clave del panel, y en
  la URL pública no puede leer datos de otras campañas.
- Dos personas suben una versión a la vez en la misma campaña: las versiones se numeran sin huecos
  ni duplicados.
- Se borra o se despublica un día del evento con una campaña publicada que lo usa: la campaña pasa
  a «Requiere revisión» y esa opción deja de aceptar registros con el mensaje de sesión no
  disponible.
- El almacenamiento de archivos no está disponible: la consola informa del error al subir y la URL
  pública sigue sirviendo la última versión publicada gracias a su copia en caché.
- Se reutiliza una campaña en otro evento: la copia se revisa contra el evento nuevo y nunca hereda
  descartes ni mapeos del original.

## Requirements *(mandatory)*

### Functional Requirements

**Campañas y versiones**

- **FR-001**: El sistema MUST permitir crear, renombrar, pausar, reanudar y archivar campañas
  dentro de un evento. Un evento puede tener varias campañas y cada campaña pertenece a un único
  evento.
- **FR-002**: Cada campaña MUST tener un identificador interno ordenable por tiempo y un código
  público corto, único, legible y no adivinable por enumeración, que forma su URL pública.
- **FR-003**: El sistema MUST aceptar la subida de un archivo HTML (máx. 5 MB) por campaña y
  guardarlo como una versión nueva, inmutable y numerada de forma consecutiva, con su huella de
  contenido, tamaño, autor y fecha.
- **FR-004**: Subir un HTML idéntico (misma huella) a la versión vigente MUST NOT crear una
  versión nueva.
- **FR-005**: El sistema MUST permitir duplicar una campaña, en el mismo evento o en otro, copiando
  solo el HTML vigente.
- **FR-006**: El contenido HTML MUST guardarse en un almacenamiento de archivos externo a la base
  de datos. El CRM guarda solo los metadatos que permiten localizarlo y verificarlo.

**Vista previa**

- **FR-007**: La consola MUST mostrar la vista previa de cualquier versión en tamaño escritorio y
  en tamaño móvil, aislada de la sesión de la consola, de modo que los scripts del HTML no puedan
  leer ni la sesión ni la clave del panel.

**Revisión del agente**

- **FR-008**: Cada versión nueva MUST pasar de forma automática por una revisión contra el evento:
  días (fecha y día de la semana), mes, año, hora de inicio y sede.
- **FR-009**: Cada hallazgo MUST incluir tipo, severidad (bloqueante o aviso), el fragmento exacto
  del HTML, el valor que dice el CRM y la corrección sugerida.
- **FR-010**: Una incongruencia entre el día de la semana y la fecha, o una fecha fuera del evento,
  MUST detectarse de forma determinista, aunque el agente de IA no esté disponible.
- **FR-011**: Mientras quede algún hallazgo bloqueante abierto, la campaña MUST NOT poder
  publicarse. Descartar un hallazgo MUST exigir un motivo y dejar rastro en la auditoría.
- **FR-012**: El agente MUST NOT modificar el HTML: propone correcciones y una persona sube la
  versión corregida (constitución VII).
- **FR-013**: Una revisión MUST quedar marcada como desactualizada si cambian los días, las horas
  o la sede del evento después de hacerla.

**Publicación y registro**

- **FR-014**: El sistema MUST detectar en el HTML el formulario (nombre, teléfono, correo) y el
  selector de día, y proponer el mapeo de cada opción a un día del evento. Una persona lo confirma
  antes de publicar.
- **FR-015**: Publicar MUST fijar la versión publicada, devolver la URL pública y el endpoint de
  registro vinculado, y dejar la publicación en la auditoría.
- **FR-016**: La URL pública MUST servir la versión publicada, verse bien en móvil y escritorio y
  conectar el formulario al registro de asistentes que ya funciona en producción, con
  consentimiento, QR y enlace a WhatsApp. No se crea otro flujo de registro.
- **FR-017**: El registro que llega desde una campaña MUST guardar la campaña, la versión y las
  UTM. Las landings que ya existen fuera de las campañas MUST seguir registrando igual que hoy.
- **FR-018**: Una campaña pausada o archivada MUST responder en su URL con una página neutra de
  «registro no disponible».

**Atribución y bot**

- **FR-019**: Cuando una persona con registro atribuido pide su entrada por WhatsApp con el texto
  contrato, el bot MUST asociar esa conversación a la campaña del registro, sin cambiar el texto.
- **FR-020**: La consola MUST mostrar por campaña: visitas, registros, pidió la entrada,
  confirmados y asistieron.

### Key Entities

- **Campaña**: pertenece a un evento. Nombre, código público, estado (Borrador, En revisión, Con
  hallazgos, Lista, Publicada, Pausada, Archivada), versión vigente, versión publicada y mapeo de
  opciones a días.
- **Versión de campaña**: número consecutivo dentro de la campaña, localizador del archivo, huella,
  tamaño, autor y fecha. Inmutable.
- **Revisión**: una por cada versión revisada. Estado (En curso, Sin hallazgos, Con hallazgos, No
  disponible, Desactualizada), huella de los datos del evento usados y hallazgos.
- **Hallazgo**: tipo, severidad, fragmento, valor esperado, corrección sugerida y estado (Abierto,
  Descartado con motivo y autor, Resuelto por una versión nueva).
- **Atribución de registro**: vincula el registro de un asistente con la campaña, la versión y
  las UTM de origen.
- **Visita de campaña**: contador por campaña y día para el embudo. No guarda datos personales.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Marketing publica una campaña nueva, desde la subida del HTML hasta tener la URL en
  la mano, en menos de 5 minutos y sin ayuda técnica.
- **SC-002**: El 100 % de las incongruencias entre día de la semana y fecha, y de las fechas fuera
  del evento, en el conjunto de prueba (las dos landings de RENASER WEEK y tres casos sembrados) se
  detectan antes de publicar.
- **SC-003**: Ninguna campaña se publica con un hallazgo bloqueante abierto que no tenga su
  descarte registrado en la auditoría.
- **SC-004**: La landing publicada abre en un móvil con 4G en menos de 3 segundos y el formulario
  se puede usar sin zoom en pantallas de 360 px de ancho.
- **SC-005**: El 100 % de los registros hechos por la URL de una campaña aparecen atribuidos a esa
  campaña en su ficha y en el tablero.
- **SC-006**: Las landings que ya estaban publicadas antes de esta funcionalidad siguen registrando
  sin cambios. El test de contrato del registro y del texto del bot sigue en verde.

## Assumptions

- Cada campaña pertenece a un solo evento (decidido el 30/09/2026). Las opciones del selector se
  mapean a los días de ese evento. Una landing que junte varios eventos, como RENASER WEEK con
  cuatro eventos, se resuelve con una campaña por evento o se deja para más adelante.
- El HTML se guarda en almacenamiento de objetos (decidido el 30/09/2026) y en local se usa una
  implementación falsa sobre disco.
- Solo el equipo con la clave del panel gestiona campañas. No hay roles nuevos.
- La URL pública vive en el mismo dominio del CRM (hoy `crm.23-21-173-90.sslip.io`, mañana
  `eventos.renaser.pe`), así que el registro no necesita CORS.
- El agente de revisión usa el mismo servicio de agentes y el mismo modelo que ya están en
  producción, y queda trazado igual que los demás.
- El texto `Hola, quiero mi entrada (<slug>)` y el registro de asistentes existente no cambian. Los
  campos nuevos del registro son opcionales.
- Quedan fuera: editar el HTML dentro de la consola, generar landings con IA, pruebas A/B con
  reparto automático de tráfico y publicar anuncios en Meta desde el CRM.
