# El bot le escribe a quien dejó sus datos en la landing y no terminó de registrarse

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

## Objetivo

Recuperar a quien llega a una landing desde la publicidad, deja su nombre y su celular, marca la casilla que permite
escribirle por WhatsApp, y se va sin terminar de registrarse.

El bot **lee hasta dónde llegó** la persona y le escribe **un solo mensaje**, con su nombre, sobre el o los eventos que
dejó a medias. Si responde, sigue la inscripción por chat, como hoy: días, pago y pase.

**Hay muchos eventos y una persona puede dejar varios a medias.** Pasa en dos casos:
- llena varias landings;
- en una misma landing cada día es un evento propio del CRM.

Por eso la spec define cómo se juntan, para que nunca reciba un mensaje por evento ni dos mensajes seguidos del mismo
número. La plantilla es la misma para todos los eventos: el nombre de la persona y el de los eventos se llenan solos.

Lo pidió Ricardo el 02/11/2026. Es la «landing que guarda mientras escribes» que él vio en otra publicidad, hecha con
permiso. No entran los formularios instantáneos de Meta.

## Contexto

**Comportamiento actual:**
- La landing manda los datos al CRM solo al pulsar «Registrarme» (`POST /api/intake`, desde
  `crm-ui/src/landing/registro.ts`). Si no lo pulsa, no se guarda nada.
- El guion monta la casilla de consentimiento y valida el celular.
- La lista de sesiones de la landing lleva cada día a **un evento distinto del CRM**.
- El consentimiento de hoy (`2026-09-v1`) se acepta al registrarse y no cubre escribirle a quien no se registró.
- Quien se registra en un evento de pago y no paga ya tiene su seguimiento en la spec 023: la reserva, su vencimiento y
  el aviso.
- El bot inscribe por chat con los recorridos de la spec 012 y respeta el horario y los topes de contacto.
- Con la spec 025, cada evento tiene su número; esta rama sale de la 025.

**Pantallas o procesos afectados:** el guion de registro de la landing, el CRM (interesados y envío) y el bot (respuesta
a la plantilla y lista de eventos).

**Referencias:**
- constitución, principios I y II;
- specs 012, 023 y 025.

## Hasta dónde llegó (etapa por evento)

El guion de la landing informa la etapa de cada evento. El CRM guarda la más avanzada, que nunca baja.

| Etapa | Qué hizo la persona | Qué se le ofrece |
|---|---|---|
| `DATOS` | Escribió su nombre y su celular, y marcó la casilla, sin elegir día | «¿Te interesa *{evento}*? ¿Te ayudo a inscribirte?» |
| `DIA` | Además eligió un día (y con él, el evento) | «Vimos que elegiste *{evento}* ({día}). ¿Te ayudo a terminar tu inscripción?» |
| `REGISTRADO` | Pulsó «Registrarme» y el CRM lo inscribió, aunque falte pagar | **Nada de esta spec.** Si falta pagar, lo atiende la spec 023. |

## Reglas con varios eventos

1. **Un interesado por persona y evento**, identificado por celular y evento. Volver a llenar el formulario solo
   actualiza el nombre y la etapa.
2. **Se espera a que termine.** El plazo de 30 minutos (configurable entre 10 y 1440) cuenta desde su **última**
   actividad en cualquier landing. Mientras siga llenando formularios, se espera, y al final se decide todo junto.
3. **Un solo mensaje por persona y por número de WhatsApp.**
   - Todos sus eventos pendientes que atiende el mismo número van en **un mensaje**: «¿Te interesa *A* o *B*?».
   - Con más de tres: «*A*, *B* o 2 eventos más».
   - El mensaje con día solo se usa cuando hay un único evento pendiente en etapa `DIA`.
4. **Números distintos, mensajes distintos.** Si un evento es del número de Renaser y otro del de Kelin (spec 025), cada
   número manda el suyo, porque son marcas distintas. Cada uno lleva solo sus eventos.
5. **Quedan fuera del mensaje los eventos donde ya no hace falta:**
   - ya se inscribió (por la landing, por chat o por cualquier otro medio);
   - el evento ya pasó, está despublicado o no tiene días abiertos;
   - ya se le escribió antes por ese evento.

   Si no queda ninguno, no se envía nada.
6. **Si ya está conversando con ese número**, porque le escribió en las últimas 24 h:
   - no se manda plantilla;
   - si el bot la atiende sin un recorrido abierto, el mismo ofrecimiento va como un **mensaje normal** dentro de su
     ventana, que es gratis y no necesita plantilla;
   - si está en un recorrido o con una persona del equipo, no se le manda nada, porque ya está en contacto.
7. **Al responder:**
   - **«Sí, inscribirme» con un solo evento:** empieza su inscripción, igual que si hubiera escrito con el código, y la
     saluda por su nombre.
   - **«Sí» con varios eventos:** el bot muestra la lista de esos eventos, con el día y el precio de cada uno, para que
     elija. Puede inscribirse a más de uno, uno tras otro.
   - **«Ahora no»:** el bot responde «Entendido, {nombre}. Si cambias de idea, escríbenos por aquí. 🙌», y todos los
     eventos de ese mensaje quedan descartados.
   - **Texto libre:** el bot la atiende con esos eventos como contexto.
   - **«BAJA»:** corta todo para siempre.
8. **Tope:** como máximo **un mensaje de interés por persona, por número, cada 24 horas**. Lo que deje a medias después
   se junta en el siguiente, cuando pase el día, si sigue vigente.
9. **Nunca dos veces el mismo evento.** Un evento ofrecido no se vuelve a ofrecer, aunque la persona llene otra vez la
   landing. Ella sí puede pedirlo cuando quiera escribiendo al bot.

## Eventos de pago y gratuitos

Todo lo anterior vale igual para los dos tipos. Solo cambia cómo termina la inscripción cuando la persona responde «Sí»:

| | Evento gratuito | Evento de pago |
|---|---|---|
| En la lista de eventos (regla 7) | Muestra «Gratis» | Muestra el precio, por ejemplo «S/ 30.00» |
| Al elegirlo | Elige el día (si no lo eligió ya en la landing) y recibe su pase al instante | Elige el día y cómo pagar (Yape, transferencia o pasarela). Se le reserva el cupo (spec 023) y recibe su pase al pagar |
| Sin cupos | Pasa a la lista de espera (spec 023) | Igual que el gratuito |
| Se registró y no pagó | Aplica la etapa `REGISTRADO`: esta spec no le escribe y la reserva y su aviso son de la spec 023 | No aplica |

Un mensaje con varios eventos puede mezclar eventos de pago y gratuitos del mismo número. La lista muestra el precio o
«Gratis» de cada uno.

## Alcance

**Incluye:**
1. **La landing no se toca en esta spec** (02/11/2026, Ricardo: «solo nos toca el chatbot»).
   - Dejamos listo y documentado el endpoint del CRM `PUT` y `DELETE /api/interesados` (contrato en `plan.md` y
     `contracts/openapi-crm.yaml`). El equipo de la landing lo llama cuando la persona tiene nombre, celular válido y
     la casilla marcada, con la etapa `DATOS` o `DIA`, sin esperar a «Registrarme».
   - El aviso al pixel también lo pone ese equipo.
2. **El consentimiento nuevo y versionado** que el endpoint exige (`2026-11-v1`). El equipo de la landing muestra este
   texto en su casilla:

   > Autorizo a RENASER a escribirme por WhatsApp y correo sobre estas sesiones: mi entrada, los recordatorios y ayuda
   > para completar mi inscripción. Puedo pedir la baja en cualquier momento respondiendo BAJA.

   Se guarda con fecha, texto, versión, origen `LANDING` y la IP de la petición.
3. **El CRM guarda al interesado**, aplica las reglas 1 a 9 y pide al bot el mensaje por el número de esos eventos.
4. **Las dos plantillas de marketing**, iguales para todos los eventos:
   - `interes_evento`: «Hola {{1}} 👋 ¿Te interesa *{{2}}*? ¿Te ayudo a inscribirte?», con los botones
     [Sí, inscribirme] [Ahora no];
   - `interes_evento_dia`: «Hola {{1}} 👋 Vimos que elegiste *{{2}}* ({{3}}). ¿Te ayudo a terminar tu inscripción?», con
     los botones [Sí, terminar] [Ahora no].

   Se mandan como envío **comercial**: se respeta el horario y los topes de contacto, y fuera de horario se
   reprograman.
5. **El bot sigue la conversación**, según la regla 7.
6. **Abuso:** el endpoint público limita las peticiones por IP y por celular.

**Queda fuera:**
- los formularios instantáneos de Meta;
- una pantalla de interesados en la consola;
- un segundo mensaje por el mismo evento;
- el seguimiento del pago pendiente, que ya hace la spec 023;
- cualquier cambio en la landing: su HTML, su guion de registro y el pixel. Los hace el equipo de la landing con el
  contrato del endpoint;
- postulantes.

## Criterios de aceptación

- **AC-01:** Con nombre, celular válido y casilla marcada, sin pulsar «Registrarme», el CRM tiene al interesado con la
  etapa `DATOS`, el consentimiento `2026-11-v1`, el origen y la IP. Al elegir un día, pasa a `DIA`.
- **AC-02:** Sin la casilla, o con un celular inválido, no se guarda nada. Al desmarcar la casilla, todo lo suyo de esa
  landing queda retirado.
- **AC-03:** Un solo evento **de pago** en `DATOS`, sin registro en 30 minutos: llega `interes_evento` con su nombre por
  el número del evento. Con «Sí, inscribirme», el bot la inscribe y, al pagar, recibe su pase.
- **AC-04:** Un solo evento **gratuito** en `DIA`: llega `interes_evento_dia` con el evento y el día. Con «Sí,
  terminar», la inscribe ese día y recibe su pase.
- **AC-05:** Dos eventos del mismo número a medias (dos días de una landing, o dos landings): llega **un solo** mensaje
  «¿Te interesa *A* o *B*?». Con «Sí», el bot muestra la lista y la inscribe al que elija. El otro queda ofrecido y no
  se le vuelve a escribir por él.
- **AC-06:** Un evento del número de Renaser y otro del de Kelin: llega un mensaje por cada número, cada uno con solo
  su evento.
- **AC-07:** Inscrita a A y a medias en B (mismo número): el mensaje solo nombra B.
- **AC-08:** Si se registra antes del plazo, no se le envía nada por ese evento.
- **AC-09:** Si sigue llenando formularios, el plazo se reinicia y todo se decide junto al final.
- **AC-10:** Con BAJA no se envía nada.
- **AC-11:** Si le escribió al bot en las últimas 24 h y el bot la atiende sin un recorrido, recibe el ofrecimiento como
  mensaje normal, sin plantilla. Si está en un recorrido o con una persona del equipo, no recibe nada.
- **AC-12:** Con «Ahora no», recibe la respuesta corta y no vuelve a recibir nada por esos eventos.
- **AC-13:** Nunca recibe más de un mensaje de interés por número en 24 horas, y nunca dos veces el mismo evento.
- **AC-14:** Fuera del horario de contacto, el mensaje se reprograma. Si falta la plantilla en la cuenta del número,
  no sale por otro número y queda el motivo.
- **AC-15:** Muchas peticiones desde una IP, o para un mismo celular, en poco tiempo devuelven 429.

## Casos límite y errores

- **Cambia su celular mientras escribe:** gana el último, y lo del número anterior queda retirado si nunca se le
  escribió.
- **Un evento pasa o se despublica antes del envío:** sale del mensaje. Si no queda ninguno, no se envía.
- **El CRM o el bot no responden:** se reintenta hasta 2 horas después de la hora prevista. Después, lo pendiente vence.
- **Elige un día y después otro de la misma landing:** son dos eventos, y los dos quedan en `DIA`.
- **Celular de otra persona:** como máximo recibe un mensaje, con «Ahora no» y BAJA. Los límites frenan el abuso.

## Datos y compatibilidad

**CRM, migración aditiva V52:**
- tabla `interesado`, una fila por celular y evento, con:
  - nombre;
  - etapa: `DATOS` o `DIA`, más el día;
  - consentimiento: texto, versión, fecha, IP y origen;
  - UTM;
  - estado: `ESPERANDO`, `OFRECIDO`, `INSCRITO`, `DESCARTADO`, `RETIRADO`, `SUPRIMIDO` o `VENCIDO`;
  - `ultima_actividad`;
  - el mensaje en que se ofreció;
- tabla `interes_mensaje`: celular, número, eventos incluidos, plantilla o mensaje normal, estado del envío y motivo.

Ambas quedan en la auditoría.

**Compatibilidad:**
- `POST /api/intake` no cambia;
- una landing con el guion anterior sigue igual y no guarda interesados;
- la inscripción por chat no cambia su consentimiento.

## Verificación

**E2E HTTP bot ↔ CRM**, con el plazo acelerado: AC-03 a AC-13, con un evento de pago, uno gratuito, dos eventos del
mismo número y dos de números distintos.

**La parte de la landing se prueba por HTTP**, llamando al endpoint como lo hará el equipo de la landing:
- datos sin día → `DATOS`;
- elegir día → `DIA`;
- sin casilla → 422;
- retirar → `RETIRADO`.

**Evals de DeepSeek:** respuestas libres a la plantilla, como «cuánto cuesta», «el sábado no puedo», «quiero los dos»,
«no me interesa».

**Lo que quiero comprobar personalmente:** llenar dos días de una landing desde mi celular, no registrarme y recibir un
solo mensaje con los dos.

## Dependencias y dudas

**Requiere:**
- las plantillas `interes_evento` e `interes_evento_dia` (marketing), aprobadas en la cuenta de cada número que las
  use;
- la spec 025 (esta rama sale de la suya).

**Decisiones tomadas por defecto (ajustables):**
- plazo de 30 minutos desde la última actividad;
- un mensaje por número cada 24 horas;
- hasta tres eventos nombrados en el mensaje;
- los textos de arriba.

**Decisiones pendientes:** ninguna.
