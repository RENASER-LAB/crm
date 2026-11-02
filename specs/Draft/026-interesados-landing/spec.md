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

Recuperar a quien llega a la landing desde la publicidad, escribe su nombre y su celular, marca la casilla que permite
escribirle por WhatsApp, y se va sin pulsar «Registrarme» ni escribirle al bot.

El bot le escribe **una sola vez**, llamándola por su nombre:

> Hola Ana 👋 ¿Te interesa *Mujeres que Crean Imperios*? ¿Te ayudo a inscribirte?
>
> [Sí, inscribirme] [Ahora no]

Si responde, el bot sigue la inscripción por chat, como hoy: días, pago y pase.

**El mensaje no es de un evento en particular.** Hay muchos eventos (de pago o gratuitos, de Renaser, de Kelin y de
otros), y todos usan la **misma plantilla**: `{{1}}` es el nombre que la persona escribió y `{{2}}` es el nombre del
evento de esa landing, que se llenan solos.
- «Hola Luis 👋 ¿Te interesa *Arquitectura de la libertad*? …»
- «Hola Rosa 👋 ¿Te interesa *el evento de Kelin*? …»

Sale por el número que atiende ese evento (spec 025).

Lo pidió Ricardo el 02/11/2026. Es la opción «landing que guarda mientras escribes» que él vio en otra publicidad, hecha
con permiso. Solo se toca el seguimiento: no entran los formularios instantáneos de Meta ni cambios a la landing fuera
del guion de registro.

## Contexto

**Comportamiento actual:**
- La landing manda los datos al CRM solo al pulsar «Registrarme» (`POST /api/intake` desde
  `crm-ui/src/landing/registro.ts`). Si la persona no lo pulsa, no se guarda nada.
- El guion de registro ya monta la casilla de consentimiento (`#renaser-consentimiento`) y valida el celular
  (`telefonoValido`).
- El consentimiento de hoy («Autorizo a RENASER a enviarme por WhatsApp y correo mi entrada, los recordatorios y la
  información de esta sesión…», versión `2026-09-v1`) se acepta al registrarse y no cubre escribirle a quien no se
  registró.
- El pixel de la landing solo mide en conjunto: no entrega nombres ni celulares.
- El bot ya inscribe por chat con los recorridos de la spec 012, cuando la persona llega con el código de la campaña.
- El bot ya respeta el horario y los topes de contacto (`calendario_contacto`) para los mensajes comerciales.
- Con la spec 025, cada evento tiene su número; esta spec se apoya en ella.

**Pantallas o procesos afectados:**
- el guion de registro de la landing;
- el CRM: un endpoint público nuevo, la tabla de interesados y el envío programado;
- el bot: la respuesta a los botones de la plantilla.

**Referencias:**
- constitución, principios I (consentimiento previo) y II (baja irreversible);
- specs 012 (recorridos), 019 (bienvenida por evento) y 025 (número por evento).

## Alcance

**Incluye:**
1. **La landing guarda al interesado mientras escribe.**
   - Cuando el formulario tiene un nombre, un celular válido y la casilla marcada, el guion de registro lo manda al CRM,
     sin esperar a «Registrarme».
   - Si la persona sigue escribiendo, se actualiza: gana lo último.
   - Si desmarca la casilla, se retira.
   - Si el pixel está en la página, el guion le avisa del evento `Lead`.
2. **Consentimiento nuevo y versionado** para la casilla de la landing (versión `2026-11-v1`):

   > Autorizo a RENASER a escribirme por WhatsApp y correo sobre esta sesión: mi entrada, los recordatorios y ayuda
   > para completar mi inscripción. Puedo pedir la baja en cualquier momento respondiendo BAJA.

   Se guarda con fecha, texto, versión, origen `LANDING` y la IP de la petición. La inscripción por chat del bot no
   cambia de texto.
3. **El CRM guarda al interesado y espera.** Si en **30 minutos** no se registró, programa el mensaje. El plazo se puede
   cambiar entre 10 y 1440 minutos.
4. **Antes de enviar, el CRM comprueba** que:
   - no se inscribió a ese evento;
   - no tiene BAJA;
   - no se le escribió antes por ese evento;
   - el evento sigue publicado y con días por venir;
   - no le escribió al bot en las últimas 24 horas (si ya está conversando, el bot ya lo atiende).

   Si algo falla, no se envía y queda el motivo.
5. **El mensaje sale como plantilla de marketing** `interes_evento`, con el nombre y el evento, y los botones
   «Sí, inscribirme» y «Ahora no». Sale por el primer número del evento (spec 025) como envío comercial, así que respeta
   el horario y los topes de contacto: fuera de horario, se reprograma.
6. **El bot sigue la conversación:**
   - **«Sí, inscribirme»:** empieza la inscripción de ese evento por su campaña, como si la persona hubiera escrito con
     el código (`c:…`), y la saluda por su nombre.
   - **«Ahora no»:** responde «Entendido, Ana. Si cambias de idea, escríbenos por aquí. 🙌» y el CRM no le vuelve a
     escribir por ese evento.
   - **Si escribe texto libre:** el bot lo atiende con el contexto de ese evento.
   - **«BAJA»:** como siempre, corta todo para siempre.
7. **Abuso:** el endpoint público limita las peticiones por IP y por celular, como mínimo igual que el intake.

**Queda fuera:**
- los formularios instantáneos de Meta (Lead Ads);
- una pantalla en la consola para ver los interesados (solo queda en la base y en la auditoría);
- un segundo mensaje o recordatorio al interesado;
- cambios al HTML de la landing o a la configuración del pixel;
- postulantes.

## Comportamiento esperado

1. Ana llega a la landing de «Mujeres que Crean Imperios» desde un anuncio. Escribe «Ana Torres», su celular y marca la
   casilla. No pulsa «Registrarme» y cierra la página.
2. El CRM ya tiene a Ana como interesada, con su consentimiento, y espera 30 minutos.
3. Ana no se registró y no le escribió al bot, así que el CRM pide el envío al bot. El bot manda la plantilla por el
   número del evento: «Hola Ana 👋 ¿Te interesa *Mujeres que Crean Imperios*? ¿Te ayudo a inscribirte?».
4. Ana pulsa «Sí, inscribirme». El bot responde «¡Genial, Ana!» y sigue la inscripción de ese evento: días, pago si es
   de pago, y pase.
5. Si Ana se hubiera registrado en esos 30 minutos, no recibe nada.
6. Si pulsa «Ahora no», recibe la respuesta corta y nunca más un mensaje por ese evento.

## Referencia visual

No aplica. La casilla ya existe en el formulario; solo cambia su texto.

## Criterios de aceptación

- **AC-01:** Dado el formulario con nombre, celular válido y la casilla marcada, cuando la persona deja de escribir
  (sin pulsar «Registrarme»), entonces el CRM tiene un interesado con el consentimiento `2026-11-v1`, el origen
  `LANDING` y la IP.
- **AC-02:** Dado un formulario sin la casilla, o con un celular inválido, entonces no se manda nada al CRM.
- **AC-03:** Dado un interesado, cuando desmarca la casilla, entonces queda `RETIRADO` y no se le escribe.
- **AC-04:** Dado un interesado de un evento **de pago** que no se registró en 30 minutos, entonces recibe la plantilla
  `interes_evento` con su nombre y el evento, por el número del evento. Al pulsar «Sí, inscribirme», el bot lo inscribe
  y, tras el pago, recibe su pase.
- **AC-05:** Lo mismo con un evento **gratuito**: tras «Sí, inscribirme» y elegir el día, recibe su pase sin pago.
- **AC-06:** Dado un interesado que se registra por la landing antes de los 30 minutos, entonces no recibe la plantilla
  y queda `INSCRITO`.
- **AC-07:** Dado un celular con BAJA, entonces no se le envía nada y queda `SUPRIMIDO`.
- **AC-08:** Dado un interesado que le escribió al bot en las últimas 24 horas, entonces no recibe la plantilla.
- **AC-09:** Cuando pulsa «Ahora no», entonces recibe la respuesta corta, queda `DESCARTADO` y no vuelve a recibir nada
  por ese evento, aunque vuelva a llenar el formulario.
- **AC-10:** Si toca enviarla fuera del horario de contacto, entonces se reprograma al siguiente horario permitido.
- **AC-11:** Si la plantilla no está aprobada en la cuenta del número, entonces no sale por ningún número y queda el
  motivo.
- **AC-12:** Dados muchos envíos desde una misma IP, o para un mismo celular, en poco tiempo, entonces el endpoint
  responde 429 y no crea interesados nuevos.
- **AC-13:** La misma persona que llena el formulario varias veces queda como **un solo** interesado por evento, y nunca
  recibe más de una plantilla por evento.

## Casos límite y errores

- **Cambia su celular mientras escribe:** gana el último. El anterior queda `RETIRADO` si nunca se le escribió.
- **Dos eventos en la misma landing:** un interesado por evento elegido; si no eligió día, el primer evento de la
  landing.
- **Evento que ya pasó o se despublica antes del envío:** queda `VENCIDO` y no se envía.
- **El CRM o el bot no responden:** el interesado espera. Se reintenta hasta 2 horas después de la hora programada; si
  no, queda `VENCIDO`.
- **Celular extranjero:** se acepta con su código de país, como en el intake.
- **Celular de otra persona:** solo se le escribe una vez, con opción de «Ahora no» y BAJA. Los límites del AC-12
  frenan el abuso.

## Datos y compatibilidad

**Se guarda** (migración aditiva V52, tabla `interesado`):
- evento, campaña y nombre;
- celular normalizado;
- consentimiento: texto, versión, fecha, IP y origen;
- UTM y referencia de la campaña de la landing;
- estado: `ESPERANDO`, `ENVIADO`, `INSCRITO`, `DESCARTADO`, `RETIRADO`, `SUPRIMIDO` o `VENCIDO`;
- `enviar_en`, `enviado_en`, motivo y auditoría.

Clave única: celular y evento.

**Compatibilidad:**
- `POST /api/intake` no cambia (contrato, principio VI);
- el endpoint nuevo es aparte;
- una landing con un guion de registro anterior sigue funcionando igual: no guarda interesados.

## Verificación

**E2E HTTP bot ↔ CRM**, con el envío acelerado (plazo de 1 minuto en la prueba):
- interesado de un evento de pago → plantilla con el nombre → «Sí, inscribirme» → pago → pase;
- lo mismo con un evento gratuito;
- registrado antes del plazo, BAJA, «Ahora no» y chat abierto: no envía.

**Playwright** sobre una landing de prueba:
- llenar sin enviar → interesado;
- sin casilla → nada;
- desmarcar → retirado.

**Evals de DeepSeek:** respuestas libres a la plantilla, como «cuánto cuesta», «quiero ir con mi hermana» o «no me
interesa».

**Lo que quiero comprobar personalmente:** llenar la landing desde mi celular, no registrarme y recibir el mensaje con
mi nombre.

## Dependencias y dudas

**Requiere:**
- la plantilla `interes_evento` (categoría marketing) aprobada en Meta, en la cuenta de cada número que la use;
- la spec 025 en la misma rama base, porque esta rama sale de `025-varios-numeros-whatsapp`.

**Decisiones tomadas por defecto (se pueden cambiar):**
- plazo de 30 minutos;
- una sola plantilla por evento;
- el texto del mensaje y del consentimiento de arriba.

**Decisiones pendientes:** ninguna.
