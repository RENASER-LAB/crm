# Feature Specification: Campañas con landing HTML por evento

Estado: borrador

**Feature Branch**: `001-campanas-landing-html`

**Created**: 2026-09-30

**Status**: Draft (clarificada, pendiente de aprobación)

**Input**: User description: "Cada evento tiene campañas; dentro de una campaña hay HTML. Se debe
poder cargar un HTML y verlo en web y móvil. Un agente detecta si el HTML tiene incongruencias,
como una fecha mal puesta. Luego se asigna el endpoint correcto para registrar en el CRM y se
devuelve el HTML ya vinculado, porque se publicará en Meta y la gente se registrará desde ahí.
Identificar con UUIDv4 o v7. El bot también debe identificarlo. El HTML se guarda por campaña para
reutilizarlo o actualizarlo. Modular y escalable, reutilizando la API que ya está en producción."

## Clarifications

### Session 2026-09-30

- Q: ¿Qué pasa con una landing que ofrece días que hoy son eventos distintos (RENASER WEEK)? → A: Es
  un solo evento con varios días y se arma con varias campañas, una por día. Un evento tiene N
  campañas y cada campaña puede tener varios HTML.
- Q: Cuando una campaña tiene varios HTML, ¿qué es cada HTML? → A: Variantes con versiones: varias
  landings vivas a la vez, cada una con su historial. **Por ahora no hay URL pública**: el CRM
  entrega el HTML final ya conectado al registro, y el despliegue en un dominio se hace después
  y fuera de esta funcionalidad.
- Q: Una campaña atada a un día cuyo HTML ofrece otros días en el selector, ¿qué se hace? → A: Se
  permite, con aviso. La persona se registra al día que eligió y el registro se atribuye a la
  campaña y variante de donde vino.
- Q: Cuando el bot identifica la campaña de una persona, ¿qué hace con ese dato? → A: Flujos por
  campaña. Cada campaña puede tener su propio recorrido del bot, personalizable y editable desde la
  consola por quien la usa, sin depender de Meta (ni plantillas ni Flows de Meta), para orientar
  al bot por una ruta concreta.
- Q: ¿La ruta de campaña aplica también a quien llega a WhatsApp sin haberse registrado? → A: Sí.
  Cada campaña o variante tiene su enlace `wa.me` con un saludo editable y un código
  (`(c:<código>)`). Si el mensaje llega sin código (la persona lo borró o salió antes de
  enviarlo), el bot busca su teléfono en el CRM (atribución, registro, interesado, último
  recorrido) para saber de dónde viene. Si no hay rastro, le ofrece los **próximos eventos**
  (nunca los pasados). Cualquier ruta puede terminar en el mini formulario de inscripción por
  chat, para que confirme y quede registrada.

## Glosario

- **Evento**: lo que ya existe en el CRM, con sus días, horas y sede. Por ejemplo, RENASER WEEK,
  del 16 al 19/09.
- **Campaña**: un esfuerzo de captación dentro de un evento, opcionalmente atado a un día. Por
  ejemplo, «Riqueza · Miércoles 16».
- **Variante**: una landing concreta dentro de una campaña. Por ejemplo, «Hero negro» o «Verde»,
  una por anuncio.
- **Versión**: cada HTML subido a una variante. Es inmutable y numerada (v1, v2…).
- **HTML final**: la versión aprobada con el registro del CRM ya inyectado. Es lo que se entrega
  para desplegar.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Organizar campañas y variantes, subir HTML y verlo en escritorio y móvil (Priority: P1)

Marketing abre un evento en la consola y crea sus campañas (en RENASER WEEK, una por día). Dentro
de cada campaña crea variantes («Hero negro», «Verde») y a cada una le sube el HTML que entregó
diseño. La consola muestra la landing como la verá la gente, en escritorio y en móvil. Si diseño
manda un cambio, se sube sobre la misma variante y el historial de versiones queda a la vista.
También se puede duplicar una variante, dentro de la misma campaña o en otra, para reutilizar su
HTML.

**Why this priority**: Hoy el HTML vive en una carpeta del repo y solo lo puede preparar alguien
técnico (`npm run landing`). Guardarlo ordenado por evento, campaña y variante, y poder verlo, es la
base de todo lo demás.

**Independent Test**: En el evento RENASER WEEK, crear la campaña «Riqueza · Mié 16» y en ella las
variantes «Hero negro» y «Verde». Subir `RENASER_WEEK_V8_Hero_Final.html` a la primera y
`RENASER_WEEK_VERDE_INCONGRUENCIA_V2.html` a la segunda, ver ambas vistas previas, subir una
segunda versión a una y comprobar el historial.

**Acceptance Scenarios**:

1. **Given** un evento con días, **When** marketing crea una campaña con nombre y, si quiere, un
   día del evento, **Then** la campaña aparece en el evento sin variantes.
2. **Given** una campaña, **When** se crea una variante y se le sube un HTML válido, **Then** la
   variante queda con la v1 en estado «En revisión» y la vista previa carga en escritorio
   (1280 px) y en móvil (390 px).
3. **Given** una variante con v1, **When** se sube otro HTML, **Then** se crea la v2, la vista
   previa muestra la v2 y la v1 sigue en el historial.
4. **Given** que se sube el mismo archivo dos veces seguidas, **When** llega la segunda subida,
   **Then** no se crea otra versión y se avisa de que ese HTML ya es el vigente.
5. **Given** un archivo que no es HTML o que supera el tamaño máximo, **When** se intenta subir,
   **Then** se rechaza con un mensaje claro y la variante no cambia.
6. **Given** una variante con HTML, **When** se duplica hacia la misma campaña o hacia otra (de
   este evento o de otro), **Then** nace una variante nueva con una copia del HTML vigente como v1.
   La copia se revisa desde cero y no hereda descartes ni mapeo.

---

### User Story 2 - Revisión del agente: incongruencias que bloquean la entrega (Priority: P1)

Al subir cada versión, el sistema la compara con el evento (y con el día de la campaña, si lo
tiene) y lista lo que no cuadra: un día de la semana que no corresponde a la fecha («Jueves 18»
cuando el 18 es viernes), una fecha que no es del evento, un mes o un año equivocados, una hora de
inicio distinta o una sede distinta. Por cada hallazgo muestra el texto exacto del HTML, qué dice
el CRM y la corrección que propone. Mientras quede un hallazgo bloqueante sin resolver, esa
versión no se puede aprobar ni descargar como HTML final.

**Why this priority**: El 26/09 ya circuló una landing con fechas incongruentes. Cada error de
fecha que sale en un anuncio es gente que llega el día equivocado y soporte manual.

**Independent Test**: Subir la landing verde a una variante de un evento cuyos días no coinciden
con los del HTML. Tienen que aparecer las incongruencias y el botón «Aprobar y descargar» tiene que
quedar deshabilitado. Al descartar cada hallazgo con motivo, el botón se habilita.

**Acceptance Scenarios**:

1. **Given** una versión que dice «Jueves 18» y un evento con un día el 2026-09-18 (viernes),
   **When** termina la revisión, **Then** aparece un hallazgo bloqueante «día de la semana no
   corresponde» con el texto «Jueves 18» y la sugerencia «Viernes 18».
2. **Given** una campaña atada al miércoles 16, **When** su variante no menciona ese día en
   ningún sitio, **Then** aparece un hallazgo bloqueante: la landing no promociona el día de su
   campaña.
3. **Given** una campaña atada al miércoles 16, **When** el selector de su variante ofrece además
   el 17, el 18 y el 19, **Then** aparece un **aviso** (no bloqueo): «este HTML ofrece otros días».
   Quien elija otro día se registra a ese día, atribuido a esta campaña y variante.
4. **Given** una versión sin incongruencias, **When** termina la revisión, **Then** la variante
   queda «Lista para aprobar».
5. **Given** hallazgos abiertos, **When** alguien descarta uno, **Then** el sistema exige un motivo
   y deja en la auditoría quién lo descartó, cuándo y por qué.
6. **Given** una variante con hallazgos, **When** se sube una versión corregida, **Then** la nueva
   se revisa desde cero y los hallazgos anteriores quedan como historial.
7. **Given** que el agente de IA no responde, **When** se sube una versión, **Then** la revisión
   queda «No disponible» con las comprobaciones deterministas (día de la semana contra fecha,
   fecha fuera del evento, año). Aprobar exige confirmar de forma explícita «revisé las fechas a
   mano», y esa confirmación queda en la auditoría.
8. **Given** que cambian las fechas, horas o sede del evento después de revisar, **When** se abre la
   variante, **Then** la revisión aparece desactualizada y aprobar exige relanzarla.

---

### User Story 3 - Aprobar y entregar el HTML final conectado al CRM (Priority: P1)

Con la versión revisada, marketing confirma a qué día del evento va cada opción del selector de
sesión (el sistema lo propone) y pulsa «Aprobar y descargar». El CRM devuelve el **HTML final**:
el de diseño con el registro al CRM ya inyectado (endpoint absoluto de `POST /api/intake`,
consentimiento, QR al registrarse y enlace a WhatsApp), con la identificación de la campaña, la
variante y la versión. Ese archivo es el que después se despliega en un dominio y se enlaza desde
Meta. El CRM no lo sirve por ahora.

**Why this priority**: Es lo que convierte el HTML en registros sin que nadie toque código ni
`config.json`.

**Independent Test**: Aprobar una variante, descargar el HTML final, abrirlo servido desde un
origen distinto del CRM (autorizado en CORS) en un móvil, registrarse con un número del equipo y
comprobar que el asistente queda en el día correcto, atribuido a esa campaña, variante y versión.

**Acceptance Scenarios**:

1. **Given** una versión revisada sin bloqueos, **When** se aprueba, **Then** la consola ofrece la
   descarga del HTML final, muestra el endpoint de registro que lleva dentro y la marca como
   «Aprobada (vN)».
2. **Given** una campaña atada a un día y un HTML **sin** selector de sesión, **When** se aprueba,
   **Then** el registro va a ese día sin necesidad de mapeo.
3. **Given** un HTML con selector, **When** alguna opción no tiene día asignado o apunta a un día
   que no es del evento, **Then** no se puede aprobar hasta corregir el mapeo.
4. **Given** un HTML sin formulario, o sin alguno de los campos nombre, correo o teléfono,
   **When** termina la revisión, **Then** aparece un hallazgo bloqueante que dice qué campo falta.
5. **Given** una variante aprobada en v2, **When** se sube la v3, **Then** la v2 sigue siendo la
   aprobada (su HTML final se puede volver a descargar) hasta que la v3 se revise y se apruebe.
6. **Given** el HTML final abierto en un navegador, **When** la persona envía el formulario,
   **Then** queda registrada con el mismo registro de producción (consentimiento, QR y WhatsApp).
   El envío original del diseño (grupo de WhatsApp o Google Sheets) queda sustituido.
7. **Given** el HTML final descargado dos veces de la misma versión aprobada, **When** se comparan,
   **Then** son idénticos: la descarga es reproducible.

---

### User Story 4 - Atribución a campaña y variante, y ruta del bot por campaña (Priority: P2)

Cada registro que llega desde un HTML final queda vinculado a su campaña, su variante y su versión,
además de a sus UTM. Cuando esa persona escribe al bot, el bot reconoce su campaña, la anota en la
conversación y en la ficha, y la lleva por **la ruta de esa campaña**: las respuestas y botones que
marketing armó para ella en la consola. Si la campaña no tiene ruta propia, sigue la del evento,
como hoy. La consola muestra por campaña y por variante: registros, pidió la entrada, confirmados y
asistieron.

**Why this priority**: Permite saber qué anuncio y qué landing traen gente que de verdad asiste, y
hablarle a cada público con su propio mensaje. Depende de que el HTML final exista (US3).

**Independent Test**: Armar en la consola una ruta para una campaña. Registrarse con un número desde
su HTML final y con otro número sin campaña, escribir al bot desde ambos y comprobar que el
primero recibe la ruta de la campaña y el segundo la del evento, que cada ficha indica su variante y
que los contadores cuadran con una consulta hecha a mano.

**Acceptance Scenarios**:

1. **Given** un registro hecho desde la variante «Verde», **When** se abre la ficha del contacto,
   **Then** aparece la campaña, «Verde», la versión y las UTM.
2. **Given** esa persona escribe el texto contrato al bot, **When** el bot entrega la entrada,
   **Then** la conversación queda anotada con la campaña y la variante. El texto no cambia.
3. **Given** una persona que se registra desde dos variantes del mismo evento, **When** se cuenta,
   **Then** sigue siendo un solo registro (idempotencia por teléfono y evento) atribuido a la
   primera variante, y la segunda queda como un toque adicional.
4. **Given** una variante archivada cuyo HTML sigue desplegado en algún sitio, **When** alguien se
   registra con él, **Then** el registro entra igual (nunca se pierde un registro) y la atribución
   queda marcada como «desde variante archivada».
5. **Given** la campaña «Riqueza · Mié 16» con una ruta propia (bienvenida, «¿Qué incluye?»,
   «Cómo llegar», «Quiero mi entrada»), **When** una persona atribuida a esa campaña escribe al bot,
   **Then** recibe la bienvenida y los botones de esa ruta, no los del evento.
6. **Given** que marketing edita un texto o un botón de la ruta en la consola, **When** la persona
   vuelve a escribir, **Then** ve el cambio al instante, sin aprobar nada en Meta ni desplegar.
7. **Given** una persona sin campaña (llegó sin registrarse por un HTML final), **When** escribe,
   **Then** sigue la ruta del evento como hoy.
8. **Given** una ruta de campaña, **When** la persona pulsa «Quiero mi entrada», **Then** el efecto
   es el mismo que con el texto contrato: entrega del QR y paso a `CONFIRMADO`.
9. **Given** el enlace de WhatsApp de la variante «Verde» («Hola, quiero info de Riqueza
   (c:7k2m9qxa)»), **When** una persona **no registrada** lo envía, **Then** el bot entra en la
   ruta de esa campaña y anota el origen (campaña y variante) como interesado.
10. **Given** una persona que borró el código del mensaje o escribe «hola» a secas, **When** su
    teléfono ya tiene historia en el CRM (atribución, registro, interesado o recorrido reciente),
    **Then** el bot la lleva a la ruta de la campaña más reciente de esa historia.
11. **Given** una persona sin código y sin ningún rastro en el CRM, **When** escribe, **Then** el
    bot le ofrece los **próximos eventos** publicados (solo futuros) y, al elegir uno, sigue la ruta
    de ese evento.
12. **Given** una persona no registrada en cualquier ruta, **When** elige «Inscribirme», **Then** el
    bot le pide solo su nombre y la aceptación («SÍ, ACEPTO» con el enlace a la política). Al
    aceptar queda registrada en el evento (y el día, si la campaña lo tiene), atribuida a la
    campaña y variante de origen, y recibe su QR.

---

### Edge Cases

- Un HTML de 900 KB con imágenes en base64 tiene que subirse, previsualizarse y entregarse sin
  recortes. El límite es de 5 MB.
- Fechas escritas de muchas formas («SÁB. 19», «19/09», «sábado 19 de septiembre», «19 SEP»):
  todas cuentan en la revisión.
- Fechas que no son del evento a propósito («inscripciones hasta el 15»): se reportan como aviso,
  no como bloqueo.
- Un HTML con scripts propios: en la vista previa no puede leer la sesión ni la clave del panel.
- Dos personas suben una versión a la vez a la misma variante: las versiones se numeran sin huecos
  ni duplicados.
- Se borra o se mueve un día del evento que usa una variante aprobada: la revisión pasa a
  desactualizada. Mientras tanto, el HTML ya desplegado recibe el mensaje de «sesión no
  disponible» que ya existe en el registro.
- El HTML final se despliega en un dominio que el CRM no autorizó: el navegador bloquea el registro
  (CORS). Antes de enlazarlo en Meta hay que añadir ese dominio a los orígenes permitidos.
- El almacén de archivos no responde: la subida falla con un mensaje claro y nada cambia. La
  descarga del HTML final también falla con mensaje claro.

## Requirements *(mandatory)*

### Functional Requirements

**Organización**

- **FR-001**: El sistema MUST permitir crear, renombrar y archivar campañas dentro de un evento.
  Una campaña pertenece a un único evento y puede atarse a un día de ese evento (en RENASER WEEK,
  un evento de 4 días lleva 4 campañas, una por día).
- **FR-002**: El sistema MUST permitir crear, renombrar, duplicar y archivar variantes dentro de
  una campaña. Una campaña puede tener varias variantes activas a la vez.
- **FR-003**: Campañas, variantes y versiones MUST identificarse con un id ordenable por tiempo
  (UUIDv7). Cada variante MUST llevar además un código corto, único y no adivinable, que viaja
  dentro de su HTML final para atribuir registros.

**Versiones y almacenamiento**

- **FR-004**: El sistema MUST aceptar la subida de un HTML (máx. 5 MB) a una variante y guardarlo
  como una versión nueva, inmutable y numerada de forma consecutiva, con su huella de contenido,
  tamaño, autor y fecha.
- **FR-005**: Subir un HTML idéntico (misma huella) al vigente MUST NOT crear versión.
- **FR-006**: El HTML MUST guardarse en un almacén de archivos externo a la base de datos. El CRM
  guarda solo los metadatos para localizarlo y verificarlo.

**Vista previa**

- **FR-007**: La consola MUST mostrar cualquier versión en tamaño escritorio y móvil, aislada de la
  sesión de la consola: los scripts del HTML no pueden leer la sesión ni la clave del panel, y
  desde la vista previa no se registra a nadie.

**Revisión**

- **FR-008**: Cada versión nueva MUST revisarse de forma automática contra el evento y, si la
  campaña tiene día, contra ese día: fechas y días de la semana, mes, año, hora de inicio y sede.
- **FR-009**: Cada hallazgo MUST incluir tipo, severidad (bloqueante o aviso), el fragmento exacto
  del HTML, lo que dice el CRM y la corrección sugerida.
- **FR-010**: Las incongruencias de día de la semana contra fecha, fecha fuera del evento, año y
  formulario incompleto MUST detectarse sin IA, de forma determinista.
- **FR-011**: Descartar un hallazgo MUST exigir un motivo (5–500 caracteres) y dejar rastro en la
  auditoría.
- **FR-012**: El agente MUST NOT modificar el HTML: propone y una persona sube la corrección
  (constitución VII).
- **FR-013**: Una revisión MUST verse desactualizada si cambian los días, horas o sede del evento
  después de hacerla.

**Aprobación y entrega**

- **FR-014**: El sistema MUST proponer el día del evento de cada opción del selector de sesión, y
  una persona lo confirma. Si el HTML no tiene selector y la campaña tiene día, se usa ese día.
  Si la campaña tiene día y el selector ofrece otros días del evento, se permite con un aviso: el
  registro va al día elegido y se atribuye a la campaña y variante de origen.
- **FR-015**: Aprobar una versión MUST exigir: revisión vigente y terminada, cero hallazgos
  bloqueantes abiertos, mapeo completo con días del evento y, si la IA no estuvo disponible, la
  confirmación manual. La aprobación queda en la auditoría.
- **FR-016**: El sistema MUST entregar, para la versión aprobada, un HTML final descargable con el
  registro al CRM ya conectado: endpoint absoluto del registro de producción, consentimiento, QR y
  WhatsApp. Lleva el código de la variante, el número de versión y la meta `viewport` para móvil,
  y no se crea otro flujo de registro. Dos descargas de la misma versión MUST ser idénticas.
- **FR-017**: El registro que llega desde un HTML final MUST guardar la campaña, la variante, la
  versión y las UTM. Las landings actuales, que no traen código, MUST seguir registrando igual.
- **FR-018**: El HTML guardado de diseño MUST NOT alterarse: el HTML final se genera aparte en cada
  descarga.

**Atribución y bot**

- **FR-019**: Cuando una persona con registro atribuido escribe al bot, el bot MUST asociar la
  conversación a su campaña y variante. El texto contrato `Hola, quiero mi entrada (<slug>)` no
  cambia y conserva su efecto.
- **FR-020**: La consola MUST mostrar por campaña y por variante: registros, pidió la entrada,
  confirmados y asistieron.
- **FR-021**: Cada campaña MUST poder tener una ruta del bot propia (respuestas encadenadas por
  botones y un punto de entrada), creada y editada desde la consola con las mismas herramientas
  que los flujos por evento que ya existen. Los cambios se aplican sin intervención de Meta.
- **FR-022**: Si la persona tiene campaña y esa campaña tiene su ruta activa, el bot MUST usarla. Si
  no, usa la del evento (comportamiento actual). La baja, la pausa del bot y la entrega de la
  entrada funcionan igual en ambas rutas.
- **FR-023**: La ruta de una campaña MUST responder solo cuando la persona escribe (dentro de la
  ventana de 24 h). No inicia conversaciones ni envía nada por iniciativa propia.
- **FR-024**: El recorrido de cada persona por la ruta de su campaña MUST registrarse, sin guardar su
  texto, para medir hasta dónde llega cada campaña.
- **FR-025**: Cada campaña y cada variante MUST tener un enlace de WhatsApp generado por la consola,
  con un saludo editable y el código al final en la forma `(c:<código>)`. El bot MUST reconocer ese
  código en el primer mensaje y usar la ruta de la campaña. Este formato es un contrato nuevo, con
  su propio test, y MUST NOT alterar la lectura de `Hola, quiero mi entrada (<slug>)`.
- **FR-026**: Si el mensaje llega sin código, el bot MUST buscar el origen del teléfono en el CRM,
  en este orden: atribución más reciente, registro vigente en un evento próximo, interesado y
  recorrido de las últimas 24 h. Usa la campaña o el evento que encuentre.
- **FR-027**: Sin código ni rastro, el bot MUST ofrecer solo eventos próximos y publicados, nunca
  pasados ni en curso con el registro cerrado.
- **FR-028**: Cualquier ruta MUST poder terminar en la inscripción por chat que ya existe (nombre y
  consentimiento). La persona queda registrada con el mismo registro de producción y atribuida a
  la campaña y variante de origen, si las hay.

### Key Entities

- **Campaña**: pertenece a un evento y, opcionalmente, a un día. Nombre, estado (activa o
  archivada) y variantes.
- **Variante**: pertenece a una campaña. Nombre, código, estado (Borrador, En revisión, Con
  hallazgos, Lista, Aprobada, Archivada), versión vigente, versión aprobada y mapeo de opciones a
  días.
- **Versión**: número consecutivo dentro de la variante, localizador del archivo, huella, tamaño,
  autor y fecha. Inmutable.
- **Revisión**: una por pasada sobre una versión. Estado, huella de los datos del evento usados y
  hallazgos.
- **Hallazgo**: tipo, severidad, origen (determinista o IA), fragmento, valor esperado, sugerencia y
  estado (abierto, descartado con motivo y autor, o resuelto por una versión nueva).
- **Atribución**: vincula un asistente con la campaña, la variante, la versión y las UTM. Marca si
  es la primera y si llegó desde una variante archivada.
- **Enlace de WhatsApp de campaña**: saludo editable y código de la campaña o variante; lo genera
  la consola.
- **Ruta del bot de campaña**: las respuestas del bot que pertenecen a una campaña (en lugar de al
  evento), con su punto de entrada, activa o en borrador. Reutiliza el modelo de flujos que ya
  existe.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Marketing pasa de subir el HTML a tener el HTML final descargado en menos de 5
  minutos, sin ayuda técnica.
- **SC-002**: En el conjunto de prueba (las dos landings de RENASER WEEK y tres casos sembrados),
  se detecta el 100 % de las incongruencias de día de la semana, fecha fuera del evento y año antes
  de aprobar.
- **SC-003**: Ninguna versión se aprueba con un hallazgo bloqueante abierto sin su descarte en la
  auditoría.
- **SC-004**: El HTML final se usa sin zoom en pantallas de 360 px y registra desde un origen
  autorizado en el primer intento.
- **SC-005**: El 100 % de los registros hechos con un HTML final quedan atribuidos a su variante en
  la ficha y en el tablero.
- **SC-006**: Las landings publicadas antes de esta funcionalidad siguen registrando sin cambios, y
  el test de contrato del registro y del texto del bot sigue en verde.
- **SC-007**: Marketing crea o cambia la ruta del bot de una campaña desde la consola en menos de
  10 minutos, y el cambio se ve en el siguiente mensaje sin desplegar ni aprobar nada en Meta.
- **SC-008**: Una persona que llega por el enlace de una campaña sin estar registrada puede quedar
  inscrita desde el chat en 3 mensajes o menos (nombre, aceptación y confirmación).

## Assumptions

- **RENASER WEEK** se modela como un evento con varios días y una campaña por día, no como un
  evento por día (decidido el 30/09/2026).
- **Sin URL pública por ahora** (decidido el 30/09/2026). El CRM entrega el HTML final y el
  despliegue en un dominio se hace después, en otra funcionalidad. Ese dominio se añadirá a los
  orígenes permitidos del CRM para que el registro funcione.
- El HTML se guarda en almacenamiento de objetos (decidido el 30/09/2026). En local se usa una
  implementación falsa sobre disco.
- Solo gestiona campañas el equipo con la clave del panel. No hay roles nuevos.
- El agente de revisión usa el mismo servicio de agentes y el mismo modelo que ya están en
  producción, y queda trazado igual que los demás.
- El texto `Hola, quiero mi entrada (<slug>)` y el registro de asistentes existente no cambian.
  Los campos nuevos son opcionales.
- Como el CRM no sirve la landing, **no se cuentan visitas**. El embudo empieza en «registros».
- La ruta de campaña reutiliza los flujos por evento que ya existen (respuestas encadenadas y
  editor de `/bot`). No se usan plantillas ni WhatsApp Flows de Meta: todo son mensajes de sesión,
  dentro de la ventana de 24 h.
- Quedan fuera: servir la landing desde el CRM o desde un dominio, editar el HTML en la consola,
  generar landings con IA, repartir tráfico A/B automáticamente y publicar anuncios en Meta.
