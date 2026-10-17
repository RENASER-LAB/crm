# Feature Specification: Consola única y fácil de usar

Estado: borrador

**Feature Branch**: `integracion/local` (todo se prueba en local antes de un único PR a `main`)

**Created**: 2026-10-14

**Status**: Draft (aclarada el 14/10/2026 con las opciones recomendadas; el dueño puede cambiarlas)

**Input**: Pedido del dueño (14/10/2026): «La bandeja nueva intégrala con el diseño azul que se
maneja, no la separes» y «que sea más fácil ese tema de evento y campaña para una persona de 40
años», con los criterios de interacción de Emil Kowalski. No hay un cuello de botella que medir: el
objetivo es la facilidad de uso. Insumos: el BPMN «Del evento a la campaña», versión 2
(https://claude.ai/artifact/MEBNTP4pc8qpjdGA4ytACv), con el inventario de 37 elementos del alta;
`docs/limpieza-bot-antiguo.md`; y `specs/Draft/004-rediseno-panel-crm`, cuyas tareas T031–T036 (bandeja)
y T040–T041 (eventos y campañas) esta especificación reemplaza.

## Contexto

Hoy el equipo trabaja en dos aplicaciones. En la consola del CRM, con el diseño azul de la
spec 004, prepara eventos y campañas. En otra aplicación aparte, la bandeja del chatbot, atiende a
las personas que el bot pasa a un humano. La pantalla «Conversaciones» de la consola es la del bot
antiguo: desde que el bot nuevo atiende el número ya no recibe mensajes, así que confunde.

Armar una campaña hoy obliga a pasar por varias pantallas y herramientas, a escribir los mismos
datos dos o tres veces (quién dirige, cupos, ciudad), a volver al evento para encender
«Publicado» y la inscripción por WhatsApp, y a pedir un paso técnico para que el bot reconozca el
evento. Quien lo usa es una persona de unos 40 años sin perfil técnico: necesita una sola
consola, lenguaje llano y saber siempre qué falta.

El modelo de datos se mantiene: **un evento tiene una o más campañas, y una campaña tiene una o
más landings** (una por anuncio o canal; hoy se llaman «variantes»).

## Clarifications

### Session 2026-10-14

- Q: ¿La bandeja nueva va aparte o dentro del CRM? → A: Dentro de la consola del CRM, con el diseño
  azul de `main` (spec 004). «No la separes».
- Q: ¿Hay un cuello de botella que medir? → A: No. El objetivo es que crear eventos y campañas sea
  fácil para una persona de unos 40 años.
- Q: ¿Cómo se entra? → A: Sin un segundo inicio de sesión: quien entra a la consola ya puede
  atender («que no esté restringido como está»). Las respuestas quedan registradas como hechas
  desde la consola del equipo, con fecha y hora.
- Q: ¿Se duplica algo entre la consola y la bandeja del bot? → A: Hoy sí. Ambas tienen lista y chat
  de conversaciones (la de la consola lee el chat viejo, sin mensajes nuevos desde el 13/10), y la
  bandeja del bot tiene además conocimiento, seguimiento y métricas propias. Queda una sola
  pantalla de conversaciones (con el chat viejo como «Historial»), un solo lugar para lo que sabe el
  bot (el evento en el CRM), el seguimiento en la ficha de la persona y las métricas del bot como
  sección de Métricas.
- Q: ¿La bandeja aparte (la «blanca», puerto 8443) queda como respaldo? → A: No. Se quita: todo se
  integra en la consola azul. Si la consola ya tiene una función, se reutiliza; lo que solo tiene
  la bandeja del bot se agrega a la pantalla de la consola que corresponde. No se crea nada nuevo
  que ya exista. Esto enmienda el principio VIII de la constitución (atención humana sin CRM).
- Q: ¿Las landings de una campaña pueden tener otras fechas o sede? → A: No. Heredan siempre las
  fechas y la sede de su campaña.
- Q: ¿Inscripción por WhatsApp en eventos de pago? → A: Queda apagada en eventos de pago: la
  persona se inscribe pagando por el enlace de la campaña.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Atender desde la consola a quien el bot pasa a una persona (Priority: P1)

Una persona del equipo entra a la consola, ve en el menú cuántas conversaciones esperan a una
persona y las atiende ahí mismo: lee el historial, toma la conversación, responde (o envía una
plantilla aprobada si pasaron las 24 horas), la devuelve al bot o la deja resuelta. Todo con el
mismo diseño azul del resto de la consola, sin abrir otra aplicación.

**Why this priority**: es trabajo diario con personas reales esperando respuesta. Mientras la
bandeja viva en otra aplicación, el equipo puede no enterarse de que alguien espera.

**Independent Test**: con el bot en local y una conversación derivada, una persona del equipo la
atiende de principio a fin desde la consola y la persona del otro lado recibe la respuesta, sin
abrir la aplicación aparte.

**Acceptance Scenarios**:

1. **Given** tres conversaciones esperando a una persona, **When** alguien del equipo abre la
   consola, **Then** el menú y la campana muestran «3» y, al atender una, baja a «2» sin recargar.
2. **Given** una conversación derivada, **When** la persona la toma y responde, **Then** la
   respuesta sale por WhatsApp y el historial muestra si fue aceptada, entregada y leída.
3. **Given** una conversación cuya ventana de 24 horas venció, **When** la persona intenta
   responder, **Then** la consola explica por qué no puede escribir libremente y ofrece las
   plantillas aprobadas.
4. **Given** que otra persona del equipo tomó la conversación, **When** alguien más intenta
   responder, **Then** la consola dice quién la tiene y no envía nada duplicado.
5. **Given** que el CRM no responde, **When** alguien escribe al WhatsApp, **Then** el bot sigue
   atendiendo y guarda todo; las conversaciones que esperan a una persona aparecen en la consola
   en cuanto el CRM vuelve, sin perder ningún mensaje.
6. **Given** una conversación de la etapa anterior al bot nuevo, **When** alguien la busca,
   **Then** la encuentra en la pestaña «Historial» de la misma pantalla, de solo lectura.
7. **Given** una persona del equipo que ya entró a la consola, **When** abre «Conversaciones»,
   **Then** puede atender sin un segundo usuario ni contraseña.

---

### User Story 2 - Crear un evento y su primera campaña en una sola pantalla (Priority: P1)

La persona pulsa «Nuevo evento», escribe lo que sabe de memoria (nombre, quién lo dirige, fecha,
ciudad y sede) y pulsa «Crear». Lo demás aparece ya resuelto con sus valores de siempre, a la vista
y con un «Cambiar» al lado. Si el evento ya existe y es otra fecha, elige el evento y solo escribe
lo nuevo de la campaña.

**Why this priority**: es la tarea que más se repite para preparar ventas y hoy exige varias
pantallas, términos técnicos y datos repetidos.

**Independent Test**: una persona del equipo sin capacitación previa crea un evento con su
primera campaña y su primera landing sin ayuda, y comprueba que nada le pide el mismo dato dos
veces.

**Acceptance Scenarios**:

1. **Given** la consola abierta, **When** la persona crea un evento con nombre, quién lo dirige,
   fecha, ciudad y sede, **Then** quedan creados el evento, su primera campaña con esa fecha y
   sede, y su primera landing, en un solo paso.
2. **Given** un evento existente, **When** la persona crea otra campaña para otra fecha, **Then**
   no vuelve a escribir el nombre, el programa ni quién lo dirige: los hereda del evento.
3. **Given** el formulario, **When** la persona no toca nada más, **Then** el tope diario de
   mensajes, el cierre del registro, los mensajes automáticos y sus plantillas, el identificador y
   las coordenadas quedan con sus valores por defecto, visibles en texto llano («Mensajes
   automáticos: los de siempre · Cambiar»).
4. **Given** cualquier pantalla del alta, **When** la persona la lee, **Then** no aparecen
   términos técnicos (variante, slug, ruta, identificador, feed, CORS) y cada campo dice para qué
   sirve en una frase.
5. **Given** un dato inválido (fecha pasada, enlace de Maps roto), **When** la persona intenta
   crear, **Then** el error aparece junto al campo, dice qué corregir y no borra lo ya escrito.
6. **Given** «Copiar de una campaña anterior», **When** la persona elige una, **Then** todo se
   llena menos las fechas.

---

### User Story 3 - Saber qué falta y publicar la campaña (Priority: P2)

Después de crear la campaña, la persona ve una lista «Lista para publicar» con cada pieza: cada
landing con su revisión, el flyer, el enlace de WhatsApp con su QR y si el bot ya reconoce el
evento. Cada pendiente dice por qué está pendiente y tiene al lado el botón que lo resuelve. Al
aprobar, la campaña queda publicada: el evento se publica y la inscripción por WhatsApp se
enciende solos, y el enlace de WhatsApp funciona desde ese momento.

**Why this priority**: hoy nadie dice cuándo una campaña está lista, y es posible compartir un
enlace de WhatsApp que todavía no inscribe a nadie.

**Independent Test**: con una campaña recién creada, la persona llega a «publicada» usando solo
la lista, sin volver a la pantalla del evento ni pedir ayuda técnica, y una prueba con el enlace
de WhatsApp inscribe a alguien.

**Acceptance Scenarios**:

1. **Given** una campaña con la landing aprobada, el flyer listo y el enlace generado, **When** la
   persona pulsa «Aprobar y publicar», **Then** el evento queda publicado, la inscripción por
   WhatsApp encendida y el bot reconoce el evento sin ningún paso técnico adicional.
2. **Given** una revisión con un hallazgo que bloquea, **When** la persona mira la lista, **Then**
   el pendiente explica el problema en lenguaje llano y ofrece «Arreglar» o «Descartar con motivo».
3. **Given** el equipo quiere preparar la campaña sin hacerla visible todavía, **When** aprueba
   con «No publicar todavía», **Then** todo queda listo y nada se muestra al público.
4. **Given** un evento de pago, **When** se publica la campaña, **Then** la inscripción por
   WhatsApp queda apagada y la campaña invita a inscribirse pagando por su enlace de pago.

---

### User Story 4 - Borradores de landing y flyer preparados por la IA, con avance a la vista (Priority: P2)

Al crear la campaña, la IA prepara a la vez el borrador de la landing y las versiones del flyer
con los datos ya escritos. La persona ve en palabras en qué va cada pieza («Diseñando las
páginas», «Revisando que todo funcione») y puede revisar y aprobar lo que ya está listo sin
esperar al resto. Si quiere un cambio, lo pide en una frase.

**Why this priority**: elimina el formulario de varios pasos de la otra herramienta, que volvía a
pedir ciudad, quién dirige y cupos.

**Independent Test**: al crear una campaña, aparecen los borradores de landing y flyer con los
datos correctos de la campaña, sin que la persona abra otra herramienta ni vuelva a escribir
datos, y con el avance visible mientras se preparan.

**Acceptance Scenarios**:

1. **Given** una campaña recién creada con «Preparar con IA» marcado, **When** la persona abre la
   lista, **Then** ve el avance de la landing y del flyer en texto y puede revisar el que termine
   primero.
2. **Given** un borrador listo, **When** la persona lo revisa, **Then** las fechas, sedes y precios
   se ven como datos de la campaña, no como texto editable de la IA, y solo se cambian en la
   campaña.
3. **Given** que la IA falla o tarda demasiado, **When** la persona mira la lista, **Then** ve qué
   pasó, puede reintentar o subir una landing hecha afuera, y nada se publica solo.
4. **Given** que la persona desmarca «Preparar con IA», **When** crea la campaña, **Then** no se
   genera nada y puede subir su propia landing.

---

### User Story 5 - Otra landing para otro anuncio, a un clic (Priority: P3)

Para un segundo anuncio o canal, la persona pulsa «Otra landing para otro anuncio» y, si quiere,
le pone el nombre del anuncio. La nueva landing hereda todo de la campaña, tiene su propio enlace
para medir resultados y vuelve a la lista para aprobarse.

**Why this priority**: hoy es posible pero está escondido; es frecuente cuando se anuncia en más
de un canal.

**Independent Test**: desde una campaña con una landing aprobada, la persona crea una segunda
con un clic y obtiene un enlace propio que atribuye las inscripciones a esa landing.

**Acceptance Scenarios**:

1. **Given** una campaña con una landing aprobada, **When** la persona pulsa «Otra landing para
   otro anuncio», **Then** aparece una nueva landing con los mismos datos, un enlace propio y su
   revisión en la lista.
2. **Given** dos landings de la misma campaña, **When** alguien se inscribe por cada una, **Then**
   los resultados de la campaña muestran cuántas vinieron de cada landing.

---

### Edge Cases

- La persona cierra la pestaña a mitad del alta: al volver encuentra lo escrito o la campaña ya
  creada, nunca duplicados.
- Dos personas del equipo editan la misma campaña: la segunda ve un aviso y no pisa los cambios
  de la primera.
- Un evento antiguo sin quién lo dirige ni ciudad: la consola lo muestra igual y pide el dato
  solo al crear una campaña nueva.
- Un nombre de evento, sede o campaña muy largo: se corta con «…» y se lee completo al pasar el
  puntero.
- La bandeja recibe muchos mensajes seguidos: la lista no salta mientras la persona escribe.
- Una conversación de un postulante que atiende el bot: no aparece en la bandeja salvo que espere
  a una persona.
- La consola se usa en una pantalla pequeña de laptop (1366 px): todo cabe sin desplazamiento
  lateral.
- La persona tiene activado «reducir movimiento»: no hay animaciones de desplazamiento, solo
  cambios de opacidad o color.

## Requirements *(mandatory)*

### Functional Requirements

**Bandeja integrada**

- **FR-001**: La consola MUST incluir la bandeja de conversaciones del bot con el mismo diseño y
  componentes del resto de la consola (spec 004), sin depender de otra aplicación para atender.
- **FR-002**: La bandeja MUST permitir listar y filtrar conversaciones, ver el historial con el
  estado de cada mensaje (aceptado, entregado, leído), tomar, responder, enviar una plantilla
  aprobada fuera de la ventana de 24 horas, devolver al bot y marcar como resuelta: todo lo que
  hoy hace la aplicación aparte.
- **FR-003**: El servicio de conversación MUST seguir siendo la autoridad de mensajes, historial
  y toma humana; la consola no guarda una segunda copia que pueda contradecirlo.
- **FR-004**: Si el CRM no responde, el bot MUST seguir atendiendo y guardando las conversaciones;
  las que esperan a una persona MUST aparecer en la consola cuando el CRM vuelva, sin pérdidas.
- **FR-005**: El menú y la campana MUST mostrar cuántas conversaciones esperan a una persona y
  actualizarse sin recargar la página.
- **FR-006**: Cada respuesta y cada toma MUST quedar registrada como hecha desde la consola del
  equipo, con fecha y hora.
- **FR-007**: Quien ya entró a la consola MUST poder atender conversaciones sin un segundo inicio
  de sesión.
- **FR-007a**: No MUST haber contenido duplicado entre la consola y la bandeja del bot: una sola
  pantalla de conversaciones; lo que sabe el bot se edita solo en el CRM; el seguimiento vive en la
  ficha de la persona; las métricas del bot son una sección de Métricas. Si la consola ya tiene
  una función equivalente, se reutiliza; lo que solo tiene la bandeja del bot se agrega a la
  pantalla existente de la consola.
- **FR-008**: Las conversaciones de la etapa del bot antiguo MUST quedar en «Historial», de solo
  lectura y separadas de la bandeja activa.
- **FR-009**: La aplicación aparte de la bandeja (código, despliegue, puerto 8443 y enlaces) MUST
  eliminarse una vez comprobado en local que la consola cubre todas sus funciones.

**Evento y campaña**

- **FR-010**: El sistema MUST permitir crear el evento, su primera campaña y su primera landing
  desde una sola pantalla y en un solo paso.
- **FR-011**: Cada dato MUST escribirse una sola vez, en su nivel, y heredarse hacia abajo: en el
  evento el nombre, el programa y quién lo dirige (con su rol); en la campaña las fechas y
  horario, la ciudad, la sede con dirección y mapa, cómo llegar, los cupos, la modalidad, el acceso
  y el precio con su enlace de pago; en la landing el nombre del anuncio, el texto y diseño, su
  enlace propio y su revisión.
- **FR-012**: Las landings de una campaña MUST heredar siempre las fechas y la sede de su
  campaña; para otras fechas o sede se crea otra campaña.
- **FR-013**: Los ajustes que tienen un valor habitual (tope diario de mensajes, cierre del
  registro, mensajes automáticos y plantillas, identificador, coordenadas, nombre de la landing,
  saludo de WhatsApp) MUST quedar con su valor por defecto, mostrarse en texto llano y poder
  cambiarse sin una sección de «opciones avanzadas».
- **FR-014**: La consola MUST usar lenguaje llano en todo el alta y la publicación, sin términos
  técnicos, y cada campo MUST explicar en una frase para qué sirve.
- **FR-015**: El sistema MUST permitir crear una campaña copiando una anterior, con todo menos
  las fechas.
- **FR-016**: Una lista «Lista para publicar» por campaña MUST mostrar el estado de cada landing,
  del flyer, del enlace de WhatsApp con su QR y del reconocimiento del evento por el bot, con el
  motivo de cada pendiente y la acción que lo resuelve.
- **FR-017**: Aprobar y publicar MUST publicar el evento y encender la inscripción por WhatsApp
  sin volver a la pantalla del evento, salvo que la persona elija «No publicar todavía».
- **FR-018**: El bot MUST reconocer un evento publicado sin pasos técnicos, reinicios ni personas
  con acceso al servidor.
- **FR-019**: Nada MUST publicarse sin la aprobación de una persona; las aprobaciones, descartes y
  arreglos MUST conservar quién y por qué.
- **FR-020**: La IA MUST preparar, al crear la campaña y en paralelo, el borrador de la landing y
  las versiones del flyer con los datos ya escritos, salvo que la persona desmarque «Preparar con
  IA» (marcado por defecto).
- **FR-021**: La IA MUST NOT escribir ni cambiar fechas, horarios, sedes ni precios: salen de la
  campaña y se muestran como datos fijos.
- **FR-022**: El avance de cada borrador MUST verse en palabras mientras se prepara, y lo que ya
  está listo MUST poder revisarse sin esperar al resto.
- **FR-023**: El sistema MUST permitir añadir otra landing a una campaña con un clic, con su
  propio enlace de medición, heredando los datos de la campaña.

**Criterios de interacción (para toda la consola tocada por esta spec)**

- **FR-024**: Toda acción MUST responder de inmediato con una señal visible (el botón cambia, la
  fila aparece) aunque el resultado tarde; ninguna espera muestra un indicador sin texto.
- **FR-025**: Las acciones frecuentes (copiar enlace, descargar flyer, abrir una conversación,
  cambiar de pestaña) MUST ejecutarse sin confirmación y sin animaciones que retrasen; solo lo
  que no se deshace pide confirmación dentro de la página.
- **FR-026**: El movimiento MUST tener un propósito (indicar un cambio de estado o de lugar), ser
  breve y respetar la preferencia de «reducir movimiento».
- **FR-027**: Los objetivos de clic MUST ser cómodos para una persona que no usa atajos (botones
  y filas con área amplia) y los textos legibles en una laptop de 1366 px sin acercar la página.

### Key Entities *(include if feature involves data)*

- **Evento**: lo que no cambia entre fechas. Nombre, programa, quién lo dirige y su rol, mensajes
  automáticos y sus plantillas. Tiene una o más campañas.
- **Campaña**: cuándo, dónde y cuánto. Fechas y horario, ciudad, sede, cómo llegar, cupos,
  modalidad, acceso y precio, enlace de WhatsApp con su QR, flyer. Pertenece a un evento y tiene
  una o más landings.
- **Landing**: una por anuncio o canal. Nombre del anuncio, texto y diseño con sus versiones,
  enlace propio de medición, revisión y aprobación. Hereda los datos de su campaña.
- **Borrador con IA**: una propuesta de landing o flyer preparada a partir de los datos de la
  campaña, con su avance y su revisión. Nunca se publica sin aprobación.
- **Lista para publicar**: el estado de preparación de una campaña, con cada pendiente, su motivo
  y su acción.
- **Conversación**: el intercambio con una persona por WhatsApp. Su autoridad es el servicio de
  conversación: estado (atiende el bot, espera a una persona, tomada, resuelta), historial y
  quién del equipo la tomó.
- **Persona del equipo**: quien entra a la consola, atiende conversaciones y aprueba campañas.
- **Historial heredado**: las conversaciones de la etapa del bot antiguo, solo para consulta.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: En una prueba con al menos 3 personas del equipo sin capacitación previa, todas
  crean un evento con su primera campaña sin ayuda y en menos de 5 minutos de trabajo propio,
  sin contar la espera de la IA.
- **SC-002**: El camino mínimo para dejar una campaña lista baja de 36 acciones en 12 vistas y 3
  herramientas (conteo del BPMN v2) a 12 acciones o menos en no más de 2 vistas de la consola.
- **SC-003**: Ningún dato se pide dos veces en el recorrido del evento a la campaña publicada:
  0 campos repetidos entre evento, campaña, landing y flyer.
- **SC-004**: El 100 % de las acciones de atención que hoy ofrece la aplicación aparte se pueden
  hacer desde la consola, y una conversación derivada se puede atender sin abrir otra aplicación.
- **SC-005**: Una persona que escribe y queda esperando a alguien del equipo aparece en el
  contador de la consola en menos de 10 segundos.
- **SC-006**: Con el CRM detenido en una prueba local, el bot sigue respondiendo y, al volver el
  CRM, el 100 % de los mensajes recibidos aparecen en la consola.
- **SC-009**: 0 pantallas duplicadas: cada función (conversaciones, conocimiento del bot,
  seguimiento, métricas del bot) existe en un solo lugar de la consola.
- **SC-007**: El enlace de WhatsApp de una campaña recién publicada inscribe a una persona de
  prueba al primer intento, sin ningún paso técnico entre la aprobación y la prueba.
- **SC-008**: En la prueba de SC-001, al menos 2 de cada 3 personas califican el alta como
  «fácil» o «muy fácil», y ninguna menciona no saber qué faltaba para publicar.

## Assumptions

- La persona usuaria es del equipo de RENASER, de unos 40 años, sin perfil técnico, y trabaja en
  una laptop. El uso en el celular no es objetivo de esta entrega, como en la spec 004.
- Se reutilizan el armazón, los componentes y el acento azul de la spec 004; esta spec no cambia
  el diseño visual base, solo lo extiende a la bandeja y al alta.
- No hay un cuello de botella que medir: el BPMN v2 se usa como mapa del recorrido y como conteo
  de referencia, no como meta de rendimiento.
- El bot reconoce todos los eventos de la cuenta; solo se le publican los que están publicados y
  tienen fechas futuras, como hoy.
- Quién dirige se escribe en el evento y puede cambiarse para una campaña concreta; el precio va
  por campaña.
- «Preparar con IA» viene marcado por defecto. Cada campaña cuesta del orden de 4 llamadas al
  modelo de texto y un diseño de landing con tope de 2,5 USD; ese costo queda visible en el uso de
  IA, como hoy.
- Los restos del bot antiguo en el alta (ayudas que lo describen y llamadas a rutas borradas) se
  quitan antes, en la rama de limpieza que ya está en curso, y no forman parte de esta spec.
- Publicar el flyer en Instagram sigue siendo manual; queda fuera de alcance.
- La pantalla de conversaciones heredada se conserva como pestaña «Historial» y como bandeja
  manual si alguna vez se vuelve a la fase de retorno.
- Quitar la bandeja aparte enmienda el principio VIII de la constitución; la enmienda (versión
  3.0.0) va en el mismo cambio, con su motivo.
- Todo se prueba primero en local sobre la rama `integracion/local`; después va un único PR a
  `main` y el despliegue habitual.
