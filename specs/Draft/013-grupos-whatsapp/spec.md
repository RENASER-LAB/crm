# Feature Specification: Grupos de WhatsApp por zona, campaña y evento

Estado: borrador

**Feature Branch**: `013-grupos-whatsapp` (desde `origin/main` f598075, con las specs 011 y 012 en producción)

**Created**: 2026-10-15

**Status**: Draft (sin ronda de aclaraciones: las decisiones del dueño están abajo y los supuestos en
[Assumptions](#assumptions); el dueño puede cambiarlos)

**Input**: Pedido del dueño (Ricardo, 15/10/2026): «El chatbot y el sistema deben poder seleccionar el grupo de
WhatsApp por campaña o por evento. Cada campaña tiene su grupo. Debe ser un CRUD: si es otra zona, por ejemplo
Tacna, hay que poder crear el grupo de Tacna.» Precisión posterior: «cuando le hablan al bot, le da el grupo de
WhatsApp para que se una, recordando DE DÓNDE ES la persona; en base a eso le manda el link del grupo». Último
caso: la persona se muda o asiste a un evento de otra ciudad.

## Contexto

Hoy el bot de la conversación invita a **un solo grupo** de WhatsApp, el de la variable
`CONVERSATION_GRUPO_WHATSAPP_URL`, a quien llega desde redes (`dominio/captacion.py`) y a quien toca «unirse al
grupo» en un recorrido (spec 012, acción `UNIRSE_GRUPO`). Ese enlace no se puede cambiar sin tocar la
configuración del servidor y no distingue zonas: una persona de Cusco recibe el grupo de Arequipa. Además hay
un grupo para quienes viven fuera del Perú.

El objetivo es que el equipo mantenga, desde la consola que ya usa, **la lista de grupos** (uno por zona, más el
de «fuera del Perú»), los asigne a una campaña o a un evento, y que el bot dé a cada persona **el grupo que le
corresponde según de dónde es**, sin volver a preguntárselo y sin equivocarse de grupo.

Regla que no cambia: **la IA entiende, el código actúa**. La IA no elige ni redacta el enlace: lo pone el código
desde el dato que el CRM publicó.

## Clarifications

### Session 2026-10-15 (decisiones del dueño en conversación; no hubo preguntas nuevas)

- Q: ¿Quién manda sobre los grupos? → A: El CRM (principio V). El bot solo los usa; no inventa ni edita enlaces.
- Q: ¿Cuál es el criterio principal para elegir el grupo? → A: **La ciudad de la persona.** El grupo de la
  campaña o del evento es el respaldo, no el primer criterio.
- Q: ¿Cómo sabe el bot la ciudad? → A: La recuerda: la que dijo en esta conversación, la de su ficha (lo que el
  bot captó y envió al CRM) o la de conversaciones anteriores. Si la conoce, no vuelve a preguntar.
- Q: ¿Y si no la conoce? → A: Pregunta «¿De qué ciudad eres?» con botones de las zonas que tienen grupo activo
  más «Otra ciudad» y «Fuera del Perú», guarda la respuesta como observación a la ficha y manda el enlace.
- Q: ¿Qué pasa con una ciudad del Perú que no tiene grupo (Tacna sin crear)? → A: El grupo de la campaña (o del
  evento) si lo hay; si no, el general. Quien lo crea después en la consola lo ve funcionar sin tocar el bot.
- Q: ¿Y quien vive fuera del Perú? → A: El grupo marcado «Fuera del Perú»; si no existe, el de la campaña o el general.
- Q: ¿Qué pasa si la persona se muda? → A: Si dice una ciudad distinta a la recordada («ahora vivo en Lima»,
  «me mudé a Cusco»), se actualiza su ciudad (la anterior queda en el historial, con fecha) y desde ahí se le manda
  el grupo de la nueva ciudad. Un solo grupo por respuesta.
- Q: ¿Y si asiste a un evento de otra ciudad? → A: El bot no supone. Si su ciudad es Arequipa y entra por una
  campaña cuyo grupo es de Cusco, pregunta con botones «¿Qué grupo te paso?» con «Cusco (donde es el evento)» y
  «Arequipa (tu ciudad)». Lo que elige se respeta para esa campaña y **no cambia** su ciudad guardada.
- Q: ¿Se reenvía el mismo grupo? → A: No sin que lo pida: si ya se le mandó ese mismo enlace, el bot le dice que
  ya lo tiene y cómo pedirlo otra vez.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - El equipo mantiene la lista de grupos (Priority: P1)

Quien opera abre Ajustes y ve «Grupos de WhatsApp»: Arequipa, Cusco, Fuera del Perú. Cuando el negocio abre
Tacna, toca «Agregar un grupo», escribe el nombre, pega el enlace, anota las ciudades que cubre y guarda. Puede
cambiar el enlace, corregir las ciudades o apagar un grupo.

**Why this priority**: sin la lista no hay nada que elegir; es el CRUD que pidió el dueño.

**Independent Test**: crear Tacna con enlace `https://chat.whatsapp.com/ABC…?mode=ems_copy_t`, ver que queda
guardado sin parámetros; cambiar sus ciudades; apagarlo; la auditoría muestra cada paso.

**Acceptance Scenarios**:

1. **Given** Ajustes, **When** el equipo agrega «Tacna» con enlace, ciudades «Tacna, Ilo» y guarda, **Then** el
   grupo aparece activo y el enlace queda como `https://chat.whatsapp.com/<código>`.
2. **Given** un enlace que no es de `chat.whatsapp.com`, **When** guarda, **Then** el mensaje dice en llano que
   pegue el enlace de invitación del grupo y no se guarda nada.
3. **Given** que «Cusco» ya cubre «Cusco», **When** otro grupo activo quiere cubrir «cusco» (con tilde o en
   mayúsculas), **Then** se rechaza diciendo qué grupo ya la cubre.
4. **Given** un grupo asignado a una campaña, **When** se «Quita», **Then** se **desactiva** (no se borra) y la
   lista dice «Apagado»; uno sin uso se borra de verdad tras confirmar.
5. **Given** dos personas editando el mismo grupo, **When** la segunda guarda con una revisión vieja, **Then**
   recibe un 409 y ve cómo quedó.

### User Story 2 - Cada campaña (o evento) tiene su grupo (Priority: P1)

Al crear o editar una campaña, y en la ficha del evento, hay un selector «Grupo de WhatsApp» con los grupos
activos y «+ Nuevo grupo». La campaña manda sobre el evento; si ninguno elige, se ve «Sin grupo: el bot usará
el general». En «Lista para publicar» aparece un aviso si la campaña no tiene grupo.

**Independent Test**: asignar Arequipa a una campaña y ver que la ficha lo muestra, que «Lista para publicar»
deja de avisar y que el feed lleva el grupo efectivo.

**Acceptance Scenarios**:

1. **Given** un evento con grupo Cusco y una campaña sin grupo, **When** se ve la campaña, **Then** dice «Usa el
   del evento: Cusco».
2. **Given** la misma campaña con grupo Arequipa, **Then** dice «Arequipa» y manda sobre el del evento.
3. **Given** una campaña sin grupo propio ni del evento, **Then** «Lista para publicar» tiene un renglón
   «Grupo de WhatsApp» pendiente con la acción «Elegir grupo», que **no** impide publicar.
4. **Given** «+ Nuevo grupo» en el selector, **When** se crea ahí, **Then** queda elegido sin salir de la pantalla.

### User Story 3 - El bot da el grupo de la ciudad de la persona (Priority: P1)

Quien llega desde redes («Hola, soy Natalia y vengo de Instagram»), quien toca «Unirme al grupo» en el
recorrido de una campaña, quien escribe «quiero unirme al grupo» o quien entra con el enlace de una campaña con
grupo recibe el enlace del grupo de **su ciudad**, escrito por el código desde el dato publicado.

**Acceptance Scenarios** (orden de decisión en [Reglas de elección](#reglas-de-elección)):

1. **Given** la persona dice «Cusco» en la captación, **Then** recibe el grupo de Cusco.
2. **Given** que su ficha ya tiene «Arequipa» y toca «Unirme al grupo» en una campaña de Arequipa, **Then**
   recibe el grupo de Arequipa **sin que el bot le pregunte la ciudad**.
3. **Given** una ciudad que el bot no conoce, **When** debe dar el grupo, **Then** pregunta «¿De qué ciudad
   eres?» con botones (Arequipa, Cusco, Otra ciudad, Fuera del Perú), guarda la respuesta y manda el enlace.
4. **Given** «soy de Tacna» y ningún grupo cubre Tacna, **Then** recibe el grupo de la campaña si la hay; si no,
   el general. Tacna se guarda como su ciudad.
5. **Given** «soy de Chile», **Then** recibe el grupo «Fuera del Perú».
6. **Given** que no hay grupo alguno publicado ni general, **Then** el bot no inventa un enlace: dice que el
   equipo se lo comparte.

### User Story 4 - La persona se muda o asiste en otra ciudad (Priority: P1)

**Acceptance Scenarios**:

1. **Given** que el bot recuerda «Arequipa», **When** escribe «me mudé a Cusco», **Then** su ciudad pasa a Cusco
   (la anterior queda en el historial con su fecha) y recibe **un** grupo: el de Cusco.
2. **Given** ciudad recordada Arequipa y entra por una campaña de Cusco, **Then** el bot pregunta «¿Qué grupo te
   paso?» con «Cusco (donde es el evento)» y «Arequipa (tu ciudad)».
3. **Given** que elige Cusco para esa campaña, **Then** recibe el de Cusco, la elección se recuerda para esa
   campaña y su ciudad guardada sigue siendo Arequipa; en otra campaña de Arequipa recibe el de Arequipa.
4. **Given** que ya se le mandó el enlace de Cusco, **When** vuelve a pedir unirse sin pedir el enlace de nuevo,
   **Then** el bot dice que ya lo tiene y cómo pedirlo otra vez; si pide «reenvíame el enlace», se reenvía.

### User Story 5 - El equipo puede probarlo en producción con su número (Priority: P2)

El quickstart explica, en llano, cómo crear los grupos reales en la consola, asignar uno a una campaña, copiar
el enlace de WhatsApp de la campaña, escribir desde el celular del dueño y verificar en la Bandeja.

### Edge Cases

- Enlace con parámetros de seguimiento (`?mode=ems_copy_t`, `#…`): se quitan; solo `chat.whatsapp.com/<código>`.
- Ciudad escrita con tilde, mayúsculas o espacios de más («  CUSCO »): se compara normalizada.
- Grupo desactivado que una campaña tenía: la campaña pasa a «sin grupo efectivo» (no se le da un enlace
  apagado); el bot cae a la ciudad o al general.
- Dos grupos activos sin ciudades: sirven solo por campaña/evento.
- El CRM no responde: el bot sigue con el último catálogo que recibió (principio VIII); sin catálogo, el general.
- BAJA y ventana de 24 h: el grupo nunca se manda proactivamente; solo responde a quien escribió, dentro de la
  ventana; quien dio BAJA no recibe nada.
- «Otra ciudad»: el bot pide el nombre; lo que escriba se guarda como la escribió; si ningún grupo la cubre,
  recibe el de la campaña o el general.
- Ciudad dicha y recordada iguales salvo tildes o mayúsculas: no es una mudanza.
- La persona se muda a una ciudad sin grupo: se actualiza y recibe campaña/general; nunca dos enlaces.

## Requirements *(mandatory)*

### Reglas de elección

Para dar el grupo, el código sigue este orden (una persona recibe **un** enlace por respuesta):

1. **Mudanza**: si el mensaje dice que se mudó a una ciudad distinta de la recordada, esa ciudad se guarda (queda
   el historial) y pasa a ser la ciudad efectiva.
2. **Ciudad efectiva** = la que dijo en este turno, o la recordada (dicha antes, de su ficha o de otra
   conversación). Si no hay ninguna y hay grupos que dependen de la ciudad: se pregunta con botones y se espera
   la respuesta.
3. Con ciudad: **grupo de la ciudad** (un grupo activo cuya lista la cubre) → ese; **país distinto de Perú**
   (lista fija de países más las ciudades del grupo «Fuera del Perú») → el grupo «Fuera del Perú»; ciudad del
   Perú sin grupo → paso 5.
4. **Asiste en otra ciudad**: si hay campaña (por su código) con grupo propio o del evento, y ese grupo es
   distinto del de la ciudad de la persona, y la persona no se acaba de mudar, el bot pregunta cuál quiere y
   respeta lo que elija para esa campaña.
5. **Respaldo**: grupo de la campaña → grupo del evento → grupo general (`CONVERSATION_GRUPO_WHATSAPP_URL`) →
   ninguno (el equipo lo manda).
6. **No repetir**: si ese mismo enlace ya se le mandó, se avisa y no se reenvía salvo que lo pida.

### Functional Requirements

- **FR-001**: El CRM guarda **grupos de WhatsApp** con nombre/zona, enlace normalizado a
  `https://chat.whatsapp.com/<código>`, ciudades que cubre (lista normalizada sin tildes ni mayúsculas), marca
  «fuera del Perú» (a lo más un grupo activo la lleva) y estado activo.
- **FR-002**: CRUD en `/api/admin/grupos-whatsapp` (crear idempotente, cambiar con revisión, quitar =
  desactivar si está en uso, borrar si no), con auditoría de solo inserción y errores por campo en llano.
- **FR-003**: Un evento puede tener un grupo por defecto y una campaña uno propio; el de la campaña manda sobre el
  del evento. Solo cuenta un grupo activo.
- **FR-004**: El feed de publicaciones lleva (a) el **catálogo de grupos activos** (nombre, enlace, ciudades,
  fuera del Perú) como publicación `grupos:catalogo`, y (b) en los hechos de cada campaña el **grupo efectivo**
  (id y origen CAMPANA/EVENTO). Cambiar un grupo genera una revisión; apagar el último retira el catálogo.
- **FR-005**: La consola ofrece en Ajustes la tarjeta «Grupos de WhatsApp» (crear, cambiar, apagar/borrar), en el
  alta/edición de campaña y en la ficha del evento un selector «Grupo de WhatsApp» con «+ Nuevo grupo», y en
  «Lista para publicar» un renglón informativo si falta grupo. Sin pantalla nueva.
- **FR-006**: El bot elige el grupo según las [Reglas de elección](#reglas-de-elección) en **todos** los caminos que
  lo dan: captación desde redes, `UNIRSE_GRUPO` de los recorridos, «quiero unirme al grupo» y entrada con el
  enlace de una campaña con grupo.
- **FR-007**: La IA no elige ni redacta el enlace; lo escribe el código desde el catálogo publicado. Todo texto de
  esta función es fijo.
- **FR-008**: El bot recuerda la ciudad: la lee de las observaciones que captó de esa persona (cualquier
  conversación del mismo ámbito), que son las que llegan a la ficha. Cada ciudad nueva es una observación nueva
  con fecha; las anteriores no se borran.
- **FR-009**: Sin ciudad conocida, el bot pregunta «¿De qué ciudad eres?» con un botón por zona con grupo activo,
  «Otra ciudad» y «Fuera del Perú» (lista si son más de tres), y guarda la respuesta como observación.
- **FR-010**: Mudanza y asistencia en otra ciudad según las reglas 1 y 4; la elección por campaña no cambia la
  ciudad guardada.
- **FR-011**: El bot guarda qué enlace mandó a cada persona (y la elección por campaña) y no repite el mismo
  enlace sin pedido (regla 6).
- **FR-012**: Respeta BAJA, toma humana, calendario de contacto y ventana de 24 h; no envía nada proactivo; sin
  CRM sigue con el último catálogo.
- **FR-013**: Contratos al día: `contracts/openapi-crm.yaml` (CRUD y asignaciones, cliente de la consola
  regenerado) y `contracts/openapi-chatbot-integration.yaml` (tipo `GRUPOS` y hechos de campaña). Migración
  **V39** (CRM) y **020** (bot) solo aditivas.
- **FR-014**: Los tres grupos reales **no** van en migraciones: se crean con datos de prueba/semilla en `dev` y
  en producción desde la consola (ver quickstart).
- **FR-015**: Reglas de interacción R13 de la spec 011 en la tarjeta y los selectores: textos en llano, sin
  `confirm()` del navegador, verbos en curso, ≥ 40 px, truncado con `title`, `prefers-reduced-motion`.

### Key Entities

- **Grupo de WhatsApp** (`grupo_whatsapp`): id UUIDv7, nombre, enlace, ciudades, fuera del Perú, activo, revisión.
- **Asignación**: `grupo_whatsapp_id` opcional en `evento` y en `campana`.
- **Auditoría de grupos** (`grupo_whatsapp_auditoria`): solo inserción, con actor, acción y detalle.
- **Envío de grupo** (bot, `grupo_whatsapp_envio`): qué enlace se mandó a qué persona (y para qué campaña).
- **Elección por campaña** (bot, `grupo_whatsapp_eleccion`): lo que la persona eligió cuando era de otra ciudad.

## Success Criteria *(mandatory)*

- **SC-001**: El equipo crea el grupo de una zona nueva (Tacna) y lo ve funcionando en el bot en ≤ 2 minutos,
  sin pedir un cambio a un desarrollador.
- **SC-002**: Con el catálogo de prueba (Arequipa, Cusco, Fuera del Perú, general), el bot da el grupo correcto
  en el 100 % de los escenarios de grupos con el motor falso, y ninguna respuesta contiene un enlace que no esté
  en el catálogo publicado o en el general.
- **SC-003**: Una persona con ciudad conocida no recibe la pregunta «¿De qué ciudad eres?» (0 repeticiones).
- **SC-004**: Nunca se manda más de un enlace de grupo en una respuesta ni el mismo enlace dos veces sin pedido.
- **SC-005**: Las suites existentes siguen en verde (112 escenarios con motor falso, recorridos, `mvnw verify`,
  `ng test`, `pytest`).
- **SC-006**: La prueba piloto con el número del dueño se hace siguiendo solo el quickstart.

## Assumptions

- «Ciudad de la ficha» se lee de las observaciones que el propio bot captó de la persona (las mismas que viajan
  al CRM). Una ciudad que el equipo escriba a mano en la ficha del CRM no llega al bot: queda como mejora.
- La ciudad de la campaña (V37) sirve para ubicar su zona cuando no tiene grupo propio; el grupo efectivo de la
  campaña es lo que se compara con el de la ciudad de la persona.
- Entrar «por una campaña» es llevar su código `(c:…)`; inscribirse en un evento de otra ciudad por el chat no
  dispara la pregunta (mejora pendiente).
- Si la persona acaba de responder una ciudad distinta de la campaña (por la pregunta de ciudad), el bot también
  pregunta cuál grupo quiere (nunca supone). Por eso «una persona de Cusco que entra por una campaña de
  Arequipa» recibe la pregunta y, al elegir Cusco, el grupo de Cusco.
- Pedir el grupo con el botón «Unirme al grupo» de un recorrido o con «reenvíame el enlace» cuenta como pedido
  explícito (se reenvía); lo demás no repite un enlace ya mandado. Las preguntas de información de la captación
  («¿cuánto cuesta?») siguen respondiendo «está en el grupo» con el enlace.
- El bienvenida por el código de una campaña con grupo propio ofrece el grupo solo ante un saludo o un pedido de
  información; no interfiere con «Hola, quiero mi entrada (slug)».
- La lista de países fuera del Perú es fija en el código (Chile, Bolivia, Ecuador, Colombia, Argentina, México,
  España, Estados Unidos…); las ciudades del grupo «Fuera del Perú» la amplían.
- Los grupos son globales a la cuenta (no por evento).
