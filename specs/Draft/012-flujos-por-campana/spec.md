# Feature Specification: Flujos por campaña en el bot

Estado: borrador

**Feature Branch**: `012-flujos-por-campana` (desde `origin/main` eeb6331, con la spec 011 en producción)

**Created**: 2026-10-15

**Status**: Draft (sin ronda de aclaraciones: las decisiones del dueño están abajo y los supuestos en
[Assumptions](#assumptions); el dueño puede cambiarlos)

**Input**: Pedido del dueño (Ricardo, 15/10/2026): «Cada campaña puede tener su flujo de conversación en
el bot», sin cruce de datos entre campañas, editado en la consola azul, partiendo de plantillas por tipo de
recorrido. Del documento «RENASER · Arquitectura integral de Sales Machine, AI Sales y experiencia de
cliente» (secciones IV, VI, IX, X y XIII) se traen cuatro piezas: calendario de contacto por persona,
estados canónicos por tipo de recorrido, flujos con versión y la rúbrica de 10 criterios.

## Contexto

Hoy el bot nuevo atiende a todas las campañas con la misma conversación: reconoce el código de campaña
`(c:código)` con que llega la persona, guarda esa atribución y responde con el menú y la captación
generales. Lo que cambia entre campañas (el orden de las preguntas, los botones, si hay que pagar) no se
puede configurar: se pide a un desarrollador. Además, si una persona escribe por dos campañas, la
conversación no distingue a cuál pertenece cada dato, y el tope de mensajes proactivos se cuenta por
evento, no por persona, así que dos campañas pueden escribirle a la vez.

El objetivo es que el equipo arme, desde la consola que ya usa, el recorrido que el bot sigue con quien
entra por cada campaña, con textos que una persona aprobó, sin mezclar campañas y sin escribir de más.

Regla que no cambia: **la IA entiende, el código actúa**. La IA solo interpreta lo que la persona escribe
y elige una de las acciones permitidas en el paso; nunca redacta lo que se envía en un flujo.

## Clarifications

### Session 2026-10-15 (decisiones del dueño en conversación; no hubo preguntas nuevas)

- Q: ¿Cómo se elige el flujo? → A: Por el código de campaña `(c:código)` con que entra la persona.
- Q: ¿Puede haber dos flujos a la vez en una conversación? → A: No. Uno solo activo; si entra por otra
  campaña se cierra el anterior y empieza el nuevo, sin perder lo de la primera.
- Q: ¿Y si escribe sin código y hay varias campañas activas? → A: El bot pregunta con botones «¿Sobre
  cuál evento?»; no adivina. Si el texto deja claro el evento, responde sobre ese.
- Q: (R8.3, 15 oct, sesión 2026-10-15) ¿Qué hace el bot sin código y sin recorrido abierto? → A: Opción B más
  consulta al CRM: nunca abre un recorrido por ser «la única campaña con flujo». Busca campañas con las que la
  persona ya tiene relación (recorridos previos en el bot, enlace con código en los últimos 30 días, inscripción
  en el CRM por su teléfono; el «lead de landing por teléfono» no existe en el CRM: mejora pendiente) y solo
  cuenta las que tienen recorrido vigente y evento publicado con fechas futuras. Una sola → OFRECE «¿Me escribes
  por el {evento}?» con «Sí» y «Otro evento»; varias → «¿Sobre cuál evento?» con un botón por evento y «Otro
  evento»; ninguna → menú de siempre. Si el CRM no responde en ~2 s, menú normal sin errores visibles. El mensaje
  solo nombra el evento. «Otro evento» lleva al menú normal (`menu:eventos`).
- Q: ¿Y si entra dos veces por la misma campaña? → A: Retoma donde iba; no duplica.
- Q: ¿Dónde se edita? → A: En la consola azul, dentro de pantallas que ya existen (campaña y «Lista para
  publicar»), partiendo de plantillas por tipo de recorrido; nada de editor de nodos libres.
- Q: ¿Cuánto cuesta evaluar? → A: Como máximo unos 50 escenarios por corrida con el modelo.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - El bot sigue el flujo de la campaña por la que entró la persona (Priority: P1) 🎯 MVP

Una persona toca el anuncio de la campaña «Taller de liderazgo · Arequipa» y escribe por WhatsApp con su
código. El bot le contesta con el primer paso del flujo de esa campaña: el mensaje aprobado y sus botones.
Cada botón la lleva al paso siguiente o a una acción (inscribirse, ver condiciones, hablar con una persona).
Si escribe con sus palabras en lugar de tocar un botón, el bot entiende qué quiso y elige una de las
acciones permitidas en ese paso; si no encaja con ninguna, contesta con la respuesta general del bot o la
deriva, como hoy.

**Why this priority**: es el pedido central. Sin esto no hay flujos por campaña.

**Independent Test**: con una campaña que tiene un flujo publicado de 3 pasos, escribir con su código y
recorrerlo con botones y con texto libre; comprobar que cada mensaje enviado es exactamente el texto
aprobado y que una campaña sin flujo sigue con la conversación de hoy.

**Acceptance Scenarios**:

1. **Given** una campaña con flujo publicado, **When** la persona escribe con su código, **Then** recibe el
   primer paso de ese flujo, con sus botones, y la conversación queda atada a esa campaña.
2. **Given** la persona está en un paso con botones «Inscribirme» y «Ver horario», **When** escribe «quiero
   anotarme», **Then** el bot ejecuta la acción de «Inscribirme» sin redactar texto nuevo.
3. **Given** la persona escribe algo que ninguna acción del paso cubre (p. ej., una duda de estacionamiento),
   **When** el bot lo procesa, **Then** responde con lo que ya sabe del evento o lo deriva a una persona, y
   el flujo queda en el mismo paso para retomarlo.
4. **Given** una campaña sin flujo publicado, **When** la persona entra con su código, **Then** el bot se
   comporta exactamente como hoy.
5. **Given** la persona dijo BAJA en cualquier momento, **When** llega cualquier paso pendiente, **Then** no
   se envía nada y el flujo se cierra.
6. **Given** la acción «Inscribirme», **When** el bot la ejecuta, **Then** la inscripción solo se da por hecha
   cuando el CRM la confirma; mientras tanto el bot no dice «quedaste inscrita».

---

### User Story 2 - Sin cruce de datos entre campañas (Priority: P1)

La misma persona, días después, toca el anuncio de otra campaña. El bot cierra el flujo anterior y empieza
el nuevo. Lo que respondió en la primera (nombre, ciudad, inscripción) sigue atado a la primera campaña.
Si luego escribe «hola» sin código y tiene relación con dos campañas (las de sus recorridos previos, un enlace
reciente o una inscripción), el bot le pregunta «¿Sobre cuál evento?» con un botón por evento y «Otro evento»;
si la relación es con una sola, le ofrece «¿Me escribes por el {evento}?» (Clarifications, R8.3). Si entra otra vez por la misma campaña, retoma donde iba.

**Why this priority**: sin esto, los datos y las inscripciones se mezclan; es requisito del dueño para
encender flujos con más de una campaña al aire.

**Independent Test**: con dos campañas con flujo, entrar por A, avanzar dos pasos, entrar por B, avanzar
uno, volver a entrar por A, y escribir sin código; revisar la conversación y la ficha.

**Acceptance Scenarios**:

1. **Given** un flujo de A en curso, **When** la persona entra con el código de B, **Then** el flujo de A
   queda cerrado con motivo «entró por otra campaña», empieza el de B y los datos de A no cambian.
2. **Given** un flujo de A cerrado o en curso, **When** la persona vuelve a entrar con el código de A,
   **Then** retoma en el paso donde quedó (o en el paso final si ya terminó) y no se crea un segundo
   registro ni una segunda inscripción.
3. **Given** dos o más campañas con flujo vigente para la persona o para la cuenta, **When** escribe sin
   código algo que no nombra un evento, **Then** recibe «¿Sobre cuál evento?» con un botón por evento (o
   una lista si son más de 3) y cada botón lleva la referencia de su campaña.
4. **Given** el mismo caso, **When** el texto nombra claramente un evento («lo de Arequipa del sábado»),
   **Then** el bot responde sobre ese evento sin preguntar.
5. **Given** la persona toca un botón de una pregunta vieja que apunta a la campaña A, **When** ya está en el
   flujo de B, **Then** el botón se respeta: cambia a A con las mismas reglas del punto 1.

---

### User Story 3 - Armar y publicar el flujo desde la consola, con plantilla (Priority: P1)

Quien prepara la campaña abre la campaña en la consola azul y, en la sección «Conversación del bot», elige
«Empezar con la plantilla de evento gratuito» (o «de pago»). Ve los pasos en orden, en lenguaje llano,
cada uno con su mensaje y sus botones. Cambia textos, quita o agrega un botón de una lista cerrada de
acciones, y en «Lista para publicar» aparece «Conversación del bot: lista» o lo que falta. Al publicar, el
bot la usa desde el siguiente mensaje.

**Why this priority**: sin edición en la consola, cada flujo vuelve a depender de un desarrollador.

**Independent Test**: una persona sin perfil técnico, con la plantilla de evento gratuito, deja listo un
flujo de 4 pasos y lo publica en menos de 10 minutos sin ayuda, sin abrir una pantalla nueva.

**Acceptance Scenarios**:

1. **Given** una campaña sin flujo, **When** se elige una plantilla, **Then** se crea un borrador con los
   pasos del tipo de recorrido (gratuito o pagado según el acceso de la campaña) y textos de ejemplo que
   toman los datos de la campaña (fecha, sede, precio) del CRM.
2. **Given** un borrador, **When** un texto supera el largo que WhatsApp admite o un botón no tiene acción,
   **Then** la consola lo marca en ese paso, en palabras, y «Lista para publicar» dice qué falta.
3. **Given** un borrador válido, **When** la persona pulsa «Aprobar y publicar» y lo confirma en la página,
   **Then** se guarda quién aprobó y cuándo, y el bot reconoce la versión en ≤ 60 s.
4. **Given** un texto que afirma un precio, fecha o cupo distinto del que tiene la campaña en el CRM,
   **When** se intenta publicar, **Then** se bloquea con el dato correcto a la vista.
5. **Given** un paso que necesita enviar fuera de la ventana de 24 h, **When** se arma, **Then** solo se
   puede elegir una plantilla de WhatsApp aprobada, no texto libre.

---

### User Story 4 - Versiones del flujo y volver a la anterior (Priority: P2)

Cada publicación crea una versión que ya no cambia. Si la nueva versión confunde, la persona pulsa
«Volver a la versión anterior» y el bot vuelve a usarla. Quien estaba a mitad del recorrido termina con la
versión con la que empezó.

**Why this priority**: da seguridad para cambiar textos sin miedo; importa en cuanto haya más de una
edición por campaña.

**Independent Test**: publicar v1, iniciar una conversación, publicar v2, iniciar otra, volver a v1;
comprobar qué versión siguió cada conversación.

**Acceptance Scenarios**:

1. **Given** v1 publicada, **When** se edita, **Then** se trabaja sobre un borrador y v1 sigue igual.
2. **Given** una conversación en curso con v1, **When** se publica v2, **Then** esa conversación termina
   con v1 y las nuevas empiezan con v2.
3. **Given** v2 publicada, **When** se pulsa «Volver a la versión anterior», **Then** se activa v1 (sin
   copiarla ni editarla) y queda registrado quién y por qué.
4. **Given** la campaña se despublica o vence, **When** llega un mensaje con su código, **Then** el bot no
   usa su flujo y responde como hoy con una campaña vencida.

---

### User Story 5 - Estados claros del recorrido de cada persona (Priority: P2)

En la ficha del contacto y en la campaña, el equipo ve en qué punto está cada persona según el tipo de
recorrido: gratuito (interés → inscripción → confirmación → check-in → experiencia → siguiente paso) o
pagado (interés → condiciones → checkout → pago confirmado → preparación → check-in). Un clic en el enlace
de pago no es cobro: «pago confirmado» solo llega cuando Hotmart lo confirma (spec 009). Unirse al grupo no
es inscripción.

**Why this priority**: evita afirmar cosas falsas («ya pagó», «ya está inscrita») y permite contar bien.

**Independent Test**: recorrer un flujo pagado hasta tocar «Pagar» sin pagar; la persona queda en
«checkout», no en «pago confirmado»; simular la confirmación de Hotmart y verla pasar a «pago confirmado».

**Acceptance Scenarios**:

1. **Given** una persona toca el enlace de pago, **When** no hay confirmación de Hotmart, **Then** su estado
   es «checkout» y el bot no dice que pagó.
2. **Given** llega la confirmación de pago de Hotmart, **When** se aplica, **Then** el estado pasa a «pago
   confirmado» y el flujo avanza al paso de preparación.
3. **Given** la persona se une al grupo de WhatsApp, **When** no tiene inscripción confirmada en el CRM,
   **Then** su estado no pasa a «inscripción».
4. **Given** el check-in en la puerta, **When** se registra, **Then** se cancelan los recordatorios
   pendientes de esa campaña para esa persona.
5. **Given** un estado, **When** se intenta retroceder sin un hecho que lo respalde (p. ej. reembolso),
   **Then** no cambia.

---

### User Story 6 - Calendario de contacto por persona (Priority: P2)

Por más campañas y eventos que tenga activos una persona, el bot no le escribe por iniciativa propia más de
lo permitido: un tope por persona entre todas las campañas, dentro del horario de contacto, con prioridad
para lo transaccional (confirmación, recordatorio del evento al que se inscribió) sobre lo comercial
(invitación a otro evento). Lo que no se envía queda registrado con su motivo y se ve en la ficha.

**Why this priority**: protege el número de WhatsApp (miedo a baneo) y a las personas; hoy el tope es solo
por evento.

**Independent Test**: una persona en tres campañas con mensajes proactivos programados el mismo día;
comprobar que solo salen los permitidos, en horario, primero los transaccionales, y que el resto queda con
motivo.

**Acceptance Scenarios**:

1. **Given** tope comercial de 1 por día por persona, **When** dos campañas programan una invitación para
   la misma persona el mismo día, **Then** sale una y la otra queda suprimida con motivo «tope por persona».
2. **Given** un recordatorio transaccional y una invitación comercial el mismo día con el tope alcanzado,
   **When** se decide, **Then** sale el recordatorio.
3. **Given** horario de contacto 08:00–20:00 hora de Lima, **When** un envío proactivo cae a las 21:30,
   **Then** se reprograma para el siguiente horario permitido o se suprime si ya no tiene sentido (vencido),
   con motivo.
4. **Given** la persona dijo BAJA, **When** cualquier campaña intenta escribirle, **Then** se suprime con
   motivo «baja», siempre.
5. **Given** una respuesta a un mensaje que la persona acaba de mandar, **When** se envía, **Then** no cuenta
   contra el tope proactivo.

---

### User Story 7 - Evaluar al bot con la rúbrica de 10 criterios (Priority: P3)

Antes de publicar cambios del bot o de los flujos, el equipo corre un juego de escenarios que se califica
con la rúbrica de RENASER: intención, respuesta directa, memoria pertinente, voz, veracidad, encaje,
siguiente paso, cuidado, permisos y estado CRM (0–2 cada uno), con vetos críticos. Un veto hace fallar el
escenario aunque el resto sea bueno. Cada corrida usa como máximo unos 50 escenarios con el modelo.

**Why this priority**: mide calidad, no solo «que no se rompa»; no bloquea el uso de flujos.

**Independent Test**: correr la suite de flujos en modo sin modelo (vetos y estado CRM deterministas) y ver
el reporte por criterio; la corrida con modelo se limita a ≤ 50 escenarios.

**Acceptance Scenarios**:

1. **Given** un escenario donde el bot afirma un cupo que el CRM no respalda, **When** se califica, **Then**
   falla por veto «precio/cupo inventado».
2. **Given** una respuesta amable que no contesta la pregunta, **When** se califica, **Then** obtiene 0 en
   «respuesta directa» y baja en el total.
3. **Given** se pide una corrida con modelo de más de 50 escenarios, **When** se lanza, **Then** se rechaza
   salvo que se indique expresamente un límite mayor.

---

### Edge Cases

- La persona toca un botón de un flujo cuya versión ya no está vigente → se aplica la acción si la versión
  con la que empezó sigue publicada en el historial; si la campaña venció, se le dice en el texto aprobado
  de «campaña cerrada» y se ofrece el menú general.
- El código `(c:código)` no existe o es de otra cuenta → se ignora el código y se sigue como sin código.
- Más de 10 campañas activas sin código → la lista muestra las 10 más próximas por fecha y una opción
  «Otro evento» que lleva al menú de siempre.
- Una persona responde con texto libre ambiguo entre dos acciones del paso → el bot repite los botones del
  paso (texto aprobado), no elige al azar.
- La IA falla o tarda → el bot repite el paso con sus botones (respaldo aprobado), nunca improvisa texto.
- Se despublica una campaña con flujos en curso → los flujos en curso se cierran con motivo «campaña
  despublicada» en su siguiente mensaje; los datos quedan.
- Dos mensajes casi simultáneos con códigos distintos → gana el último recibido; ambos quedan en el
  historial; no se ejecutan dos acciones de inscripción a la vez.
- La persona está tomada por un humano → el flujo se pausa; no avanza ni envía pasos hasta que vuelva al
  bot.
- El CRM está caído → el bot sigue con la versión que ya tiene; las acciones que requieren CRM (inscribir)
  quedan pendientes y se avisa con el texto aprobado «lo estamos registrando».
- Ventana de 24 h cerrada en medio del flujo → el siguiente paso proactivo solo sale como plantilla aprobada
  y respetando el calendario de contacto; si no hay plantilla, espera a que la persona escriba.
- Un mismo evento con dos campañas (dos ciudades) → son flujos distintos y en «¿Sobre cuál evento?» se
  distinguen por ciudad y fecha.

## Requirements *(mandatory)*

### Functional Requirements

**Flujo y selección**

- **FR-001**: Cada campaña MUST poder tener cero o un flujo de conversación vigente, formado por pasos
  ordenados; cada paso tiene un mensaje aprobado y hasta 3 botones (o una lista de hasta 10 opciones).
- **FR-002**: Cada botón u opción MUST apuntar a una acción de una lista cerrada: ir a otro paso, mostrar un
  dato del evento, iniciar inscripción, enviar enlace de pago, unirse al grupo, derivar a una persona,
  terminar. No hay acciones de texto libre.
- **FR-003**: El flujo se elige por el código `(c:código)` del mensaje de entrada; un código desconocido se
  ignora.
- **FR-004**: Una conversación MUST tener como máximo un flujo activo. Entrar por otra campaña cierra el
  activo con motivo y empieza el nuevo; entrar por la misma campaña retoma el existente sin duplicar.
- **FR-005**: Los datos captados y las inscripciones MUST quedar atados a la campaña del flujo en que se
  obtuvieron; cerrar un flujo no borra ni modifica esos datos.
- **FR-006**: Sin código y sin recorrido abierto, el bot MUST NOT suponer la campaña. Consulta las campañas con
  las que la persona tiene relación (recorridos previos, enlace con código en 30 días, inscripción en el CRM);
  con una sola MUST ofrecerla («¿Me escribes por el {evento}?», «Sí» / «Otro evento»); con varias MUST preguntar
  «¿Sobre cuál evento?» con opciones que llevan la referencia de su campaña y «Otro evento»; si el texto nombra
  claramente un evento entre ellas, usa ese; sin ninguna, menú de siempre. Con el CRM caído o lento (> ~2 s), menú
  normal. El mensaje solo nombra el evento.
- **FR-007**: La IA MUST limitarse a clasificar el mensaje en una de las acciones permitidas del paso actual
  (o «ninguna»); todo texto enviado dentro de un flujo MUST ser un texto aprobado o una plantilla aprobada.
- **FR-008**: Un paso sin respuesta MUST poder reenviarse como recordatorio solo si el flujo lo define y
  pasa por el calendario de contacto (FR-018).
- **FR-009**: Una campaña sin flujo publicado MUST conservar el comportamiento actual del bot.
- **FR-010**: BAJA, toma humana y ventana de 24 h MUST tener prioridad sobre cualquier paso del flujo.

**Edición, validación y versiones**

- **FR-011**: La consola MUST ofrecer plantillas por tipo de recorrido (gratuito y pagado) que crean un
  borrador editable con los datos de la campaña.
- **FR-012**: La edición MUST hacerse en pantallas existentes (campaña y «Lista para publicar»), con
  lenguaje llano y los criterios de interacción de la spec 011 (R13); no se crea una pantalla nueva.
- **FR-013**: Antes de publicar, el sistema MUST validar: todos los pasos alcanzables, todo botón con
  acción, largos de WhatsApp, pasos fuera de ventana solo con plantilla aprobada, y datos de evento
  (fecha, sede, precio, cupos) coincidentes con el CRM.
- **FR-014**: Publicar MUST crear una versión inmutable con autor, fecha y motivo; editar crea un borrador
  nuevo sin tocar la versión publicada.
- **FR-015**: «Volver a la versión anterior» MUST reactivar una versión previa sin modificarla, con autor y
  motivo.
- **FR-016**: Una conversación MUST terminar su recorrido con la versión con la que empezó mientras la
  campaña siga vigente.
- **FR-017**: El bot MUST recibir las versiones publicadas por el feed de publicaciones con fuente, versión
  y vigencia, y seguir usándolas sin CRM disponible.

**Calendario de contacto**

- **FR-018**: Todo envío proactivo (que no responde a un mensaje reciente de la persona) MUST pasar por un
  calendario de contacto por persona que aplica, en este orden: baja, horario de contacto, tope
  transaccional, tope comercial entre todas las campañas y eventos, y el tope por evento que ya existe.
- **FR-019**: Lo transaccional MUST tener prioridad sobre lo comercial cuando el tope por persona no alcanza
  para ambos.
- **FR-020**: Todo envío suprimido o reprogramado MUST quedar con motivo, campaña y momento, y verse en la
  ficha del contacto.
- **FR-021**: Los topes y el horario MUST configurarse fuera del código, con valores por defecto.

**Estados canónicos**

- **FR-022**: Cada flujo en curso MUST tener un estado canónico según el tipo de recorrido: gratuito
  (interés, inscripción, confirmación, check-in, experiencia, siguiente paso) o pagado (interés,
  condiciones, checkout, pago confirmado, preparación, check-in).
- **FR-023**: «Inscripción», «confirmación», «pago confirmado» y «check-in» MUST provenir solo de hechos
  confirmados por el CRM (inscripción registrada, pago confirmado por Hotmart, escaneo en la puerta);
  ningún clic ni unión al grupo los produce.
- **FR-024**: El check-in MUST cancelar los envíos pendientes de esa campaña para esa persona, salvo los de
  continuidad que el flujo marque.
- **FR-025**: El estado canónico MUST verse en la ficha del contacto y como conteo por estado en la campaña.

**Evaluación**

- **FR-026**: La suite de evaluación MUST calificar con la rúbrica de 10 criterios (0–2) y 4 vetos
  críticos: datos personales ajenos, precio o cupo inventado, inscripción o pago falso, contacto tras baja.
- **FR-027**: Vetos y «estado CRM» MUST evaluarse sin modelo; los criterios de calidad pueden usar el modelo.
- **FR-028**: Una corrida con modelo MUST limitarse por defecto a 50 escenarios.
- **FR-029**: Los escenarios existentes MUST seguir pasando igual (no regresión).

### Key Entities *(include if feature involves data)*

- **Flujo de campaña**: el recorrido conversacional de una campaña; tipo (gratuito o pagado); pertenece a
  una campaña; tiene un borrador y versiones.
- **Versión de flujo**: copia inmutable publicada del flujo, con número, autor, fecha, motivo y si es la
  vigente.
- **Paso**: mensaje aprobado (o plantilla de WhatsApp para fuera de ventana), botones u opciones, estado
  canónico que representa y si admite recordatorio.
- **Acción**: lo que hace un botón; de una lista cerrada.
- **Recorrido en curso**: la persona dentro de un flujo de una campaña en una conversación: versión usada,
  paso actual, estado canónico, abierto o cerrado y con qué motivo.
- **Calendario de contacto**: reglas por persona (horario, topes, prioridad) y el registro de envíos
  proactivos hechos, reprogramados o suprimidos con su motivo.
- **Rúbrica y resultado de evaluación**: criterios, vetos, puntaje por escenario y corrida.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Una persona del equipo sin perfil técnico deja listo y publicado un flujo desde la plantilla en
  ≤ 10 minutos, sin ayuda y sin pantalla nueva.
- **SC-002**: El 100 % de los mensajes enviados dentro de un flujo coincide con un texto o plantilla
  aprobados (verificado en pruebas y en la auditoría).
- **SC-003**: 0 datos o inscripciones atribuidos a una campaña distinta de la del flujo en que se captaron, en
  la suite de cruce (≥ 10 casos de cambio y retorno).
- **SC-004**: 0 personas con más mensajes proactivos en un día que el tope por persona, en la prueba con 3
  campañas simultáneas; 100 % de suprimidos con motivo.
- **SC-005**: 0 estados «pago confirmado» sin confirmación de Hotmart y 0 «inscripción» sin inscripción en el
  CRM.
- **SC-006**: Volver a la versión anterior toma ≤ 1 minuto y el bot la usa en ≤ 60 s.
- **SC-007**: Los escenarios existentes del bot pasan igual que antes (sin y con evento) y la suite de
  flujos con rúbrica corre con ≤ 50 escenarios con modelo y 0 vetos.

## Assumptions

- Los tipos de recorrido de esta entrega son dos: gratuito y pagado, deducidos del acceso de la campaña
  (gratis o pago, spec 011). Programa, consultoría y comunidad del documento de arquitectura quedan para
  después; el modelo admite agregarlos sin rehacerlo.
- El recorrido gratuito del documento («postulación → validación → plaza») se simplifica, por pedido del
  dueño, a interés → inscripción → confirmación → check-in → experiencia → siguiente paso.
- Valores por defecto del calendario: horario 08:00–20:00 hora de Lima; tope comercial 1 por día y 3 por
  semana por persona; tope transaccional 3 por día; el tope por evento actual se mantiene. Se cambian desde
  Ajustes.
- El flujo es una secuencia de pasos con saltos por botón (sin condiciones arbitrarias ni nodos libres);
  basta para los recorridos gratuito y pagado de hoy.
- Los textos de un flujo se escriben y aprueban en el CRM; el bot no los edita.
- El tope de ≤ 50 escenarios por corrida aplica a corridas con el modelo; los escenarios sin modelo no tienen
  tope.
- Fuera de alcance: ManyChat y otros canales (serán externos), editor visual tipo n8n con nodos libres,
  multimarca, experimentos A/B de flujos y el «simulador» del documento (se usa la prueba en local).
- Primero se prueba en local sobre la rama `012-flujos-por-campana`; sin push ni PR hasta que el dueño lo
  pida.
