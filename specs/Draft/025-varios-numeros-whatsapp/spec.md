# Varios números de WhatsApp en un solo bot

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

## Objetivo

Que el mismo bot atienda más de un número de WhatsApp. Cada número tiene sus eventos, su propósito y su bienvenida, y
la información de uno nunca aparece en otro.

El primer caso es el número **+51 969 485 100 de Kelin Merma**. Atiende su evento, que también se promociona desde las
redes de Renaser, y su marca profesional. El número de Renaser sigue como hoy.

La investigación y las alternativas están en [research.md](research.md):
- un solo bot con varios números, en lugar de otro servidor o de una copia de la lógica;
- la conexión en Meta como socio de Kelin (camino A), o con una app en su portafolio como puente (camino B).

## Contexto

**Comportamiento actual** (verificado en el código; detalle en research.md R1):
- **Lo que el bot ya separa por número.** Cada número es una cuenta propia, buscada por el `phone_number_id` que manda
  Meta. Las conversaciones, los contactos, el horario de contacto, los recorridos y las plantillas ya van por cuenta. Un
  número no dado de alta se rechaza.
- **Lo que hace que se cruce la información:**
  - el bot ve **todos** los eventos publicados, sea cual sea el número al que le escriben;
  - el bot tiene un solo token de Meta y una sola firma;
  - el CRM envía recordatorios, entradas y confirmaciones de pago desde un único número;
  - la Bandeja muestra una sola cuenta;
  - las landings y el botón de redes a WhatsApp usan un único número.
- **Situación en Meta.** El número de Kelin está en **su** portafolio, que ya pasó la verificación de negocio de Meta.
  El token de Renaser no lo alcanza hasta que se cumpla uno de los caminos de research.md R2.
  - Prueba de solo lectura: `bash deploy/revisar-numeros-meta.sh`.

**Pantallas o procesos afectados:**
- Bot: webhook, catálogo de eventos, menú, recorridos e IA.
- CRM: evento (alta y edición), envíos, enlaces de landing y del puente de redes, y Bandeja.
- Consola: formulario del evento, Ajustes y Conversaciones.

**Referencias existentes:**
- spec 016 (propósito por cuenta de redes; aquí se aplica a WhatsApp);
- spec 012 (recorridos por campaña);
- spec 024 (exportar contactos);
- [research.md](research.md).

## Alcance

**Incluye:**
1. **Dar de alta un número** en el bot, con:
   - nombre visible (por ejemplo, «Kelin Merma»);
   - propósito;
   - estado (`POR_CONECTAR`, `ACTIVO` o `PAUSADO`).

   El número de Renaser queda como **principal**.
2. **Credenciales por número, opcionales.** Un número puede usar su propio token y su propia firma de Meta (camino B).
   Si no las tiene, usa las globales (camino A).
3. **Número por evento.** Al crear o editar un evento, el equipo elige qué números lo atienden; por defecto, el
   principal. Cada número ofrece solo sus eventos.
4. **Propósito por número de WhatsApp:**
   - `EVENTOS`: el comportamiento de hoy, limitado a los eventos del número.
   - `MARCA`: si la persona escribe sin código de campaña, el bot le pregunta qué busca y responde con la guía de la
     marca (servicios, próximos eventos). Si no sabe, pasa la conversación a una persona.

   Cada número tiene además su texto de bienvenida.
5. **Enlaces a WhatsApp con el número del evento.** Las landings, los flyers y el botón de Instagram y Facebook hacia
   WhatsApp llevan al número del evento, con su código de campaña.
6. **Envíos del CRM desde el número correcto.** Recordatorios, entradas, confirmaciones de pago y plantillas salen del
   número donde se inscribió la persona; si no hay inscripción, del número del evento.
7. **Consola:**
   - la Bandeja filtra por número y muestra el número de cada chat;
   - la exportación a Excel (spec 024) se puede hacer por número.
8. **Ver si un número está conectado en Meta, sin entrar a Meta.** En Ajustes → Números de WhatsApp, el botón
   «Comprobar conexión» revisa en Meta, solo leyendo:
   - que nuestro token alcanza el número;
   - que nuestra app está suscrita a sus avisos;
   - que el número está en la nube (`CLOUD_API`) y conectado;
   - su calidad;
   - si están aprobadas las plantillas de pase, recordatorio y pago;
   - la hora del último aviso que llegó de ese número.

   Cada punto sale en verde o rojo, con lo que hay que hacer para arreglarlo. Antes de que exista ese botón, la misma
   revisión se hace con `deploy/revisar-numeros-meta.sh`. La guía incluye los pasos en Meta para los caminos A y B.
9. **Avisos de Meta (webhook) sin configuración por número.**
   - Todos los números usan la misma URL de aviso que ya existe. El bot reconoce el número por el `phone_number_id` que
     trae cada aviso.
   - **Camino A:** se suscribe una vez la app «Renaser Lab CRM» a la cuenta de WhatsApp de Kelin
     (`POST /{waba}/subscribed_apps`). Lo hace «Comprobar conexión» con un botón «Suscribir», previa confirmación.
   - **Camino B:** en la app del portafolio de Kelin se pone la misma URL y se carga su firma en el servidor.

**Queda fuera:**
- el registro integrado de Meta, para que cada profesional conecte su número solo (posible spec futura si llegan más
  profesionales);
- mover el número de Kelin a un portafolio de Renaser;
- cambiar los propósitos de las cuentas de Instagram y Facebook (spec 016); solo cambia el número al que lleva su
  botón;
- envíos masivos o que inicie la empresa desde el número nuevo, más allá de los recordatorios de quien se inscribió;
- facturación en Meta y líneas de crédito;
- **todo lo de postulantes**: su flujo sigue solo en el número principal, no se activa en números nuevos y no se toca.

## Comportamiento esperado

1. **El equipo da de alta el número.**
   - Ricardo conecta el número en Meta (camino A o B) y comprueba con el script que el token lo alcanza.
   - En Ajustes → Números de WhatsApp lo da de alta con su nombre, su propósito y su bienvenida. El token y la firma
     nunca se escriben ni se ven en la consola: se cargan en el servidor.
   - El número queda `POR_CONECTAR` hasta que llega el primer aviso de Meta firmado y válido; entonces pasa a `ACTIVO`.
2. **El equipo asigna el evento.** Al crear el evento de Kelin, elige «Kelin Merma» en «Números que lo atienden».
   - Los enlaces de sus campañas, landings y flyers apuntan al número de Kelin.
   - Si el evento se promociona desde el Instagram de Renaser, el botón también lleva al número de Kelin.
3. **Una persona escribe al número de Kelin con el código de una campaña.**
   - El bot atiende ese evento con lo de hoy: precio, fechas, sede, grupo, inscripción y pago.
   - El código registra **dónde se publicó la campaña**: la Bandeja muestra «Llegó por: campaña X».
4. **Una persona escribe al número de Kelin sin código.**
   - Con el propósito `MARCA`, el bot le pregunta qué busca y responde con la guía de Kelin.
   - Si pregunta por eventos, el menú muestra **solo** los eventos de ese número.
5. **Una persona escribe al número de Renaser.** El menú, la IA y los recorridos ven solo los eventos de Renaser, nunca
   el de Kelin.
6. **Una persona manda al número de Kelin el código de un evento de Renaser.**
   - El bot no da ningún dato de ese evento.
   - Le dice que ese evento se atiende en otro número y le pasa el enlace a WhatsApp de ese número, con el código.
7. **El CRM envía un recordatorio o una entrada.** Sale del número donde la persona se inscribió.
   - Si la plantilla no está aprobada en la cuenta de ese número, el mensaje **no** sale por otro número.
   - En cambio, queda en Pendientes con el motivo «Falta la plantilla en la cuenta de Kelin Merma».
8. **Algo falla con el número:**
   - si Meta rechaza el token, la firma no corresponde o el número está pausado, ese número no contesta;
   - el equipo ve el aviso en Ajustes y en las alertas;
   - nada se desvía al otro número.

## Referencia visual

Solo se agregan controles al diseño que ya existe: una lista de números con casillas en el formulario del evento, una
tabla en Ajustes, un filtro y una etiqueta en Conversaciones, y una opción más en «Exportar a Excel».
- Las capturas aprobadas se adjuntan en el plan.
- Escritorio: 1280 × 800. Celular: 390 × 844, sin desplazamiento lateral.

## Criterios de aceptación

- **AC-01:** Dados dos números activos, Renaser (principal) y Kelin, y dos eventos (el de Kelin, de pago, solo en el
  número de Kelin; uno gratuito de Renaser, solo en el principal), cuando alguien escribe «hola» a cada número, entonces
  cada menú lista solo su evento.
- **AC-02:** Dado el número de Kelin con propósito `MARCA`, cuando alguien escribe sin código, entonces el bot pregunta
  qué busca y responde con la guía de Kelin, sin nombrar eventos ni precios de Renaser.
- **AC-03:** Cuando alguien envía al número de Kelin el código de su campaña, entonces se registra la atribución, el
  bot ofrece su evento y la inscripción con pago termina con la entrada enviada **desde el número de Kelin**.
- **AC-04:** Cuando alguien envía al número de Kelin el código de una campaña de Renaser, entonces no recibe ningún dato
  de ese evento y recibe el enlace al número de Renaser con el código.
- **AC-05:**
  - Dado un evento de Renaser **gratuito** con inscritos por el número principal, cuando el CRM programa sus
    recordatorios, entonces salen del número principal, como hoy.
  - Dado el evento de Kelin, salen del número de Kelin.
- **AC-06:** Dada una plantilla aprobada solo en la cuenta de Renaser, cuando toca enviarla a un inscrito por el número
  de Kelin, entonces no sale por ningún número y queda pendiente con el motivo visible.
- **AC-07:** Cuando llega un aviso firmado con la firma de otra app, o de un número sin alta, entonces se rechaza y no
  se guarda nada.
- **AC-08:** Cuando el equipo marca «Kelin Merma» en el formulario del evento, entonces la landing, el flyer y el botón
  de Instagram hacia WhatsApp llevan a `wa.me/51969485100` con el código de la campaña.
- **AC-09:** Cuando el equipo filtra la Bandeja por número, entonces solo ve los chats de ese número, y cada chat
  muestra a qué número llegó.
- **AC-10:** Cuando el equipo exporta a Excel por número, entonces solo salen quienes le escribieron a ese número, sin
  postulantes.
- **AC-11:** Dados los eventos que existían antes del despliegue, entonces quedan en el número principal y el
  comportamiento del número de Renaser no cambia (todas las pruebas actuales siguen en verde).
- **AC-12:** Dado el equipo en Ajustes → Números de WhatsApp, a 1280 × 800 y a 390 × 844, entonces ve cada número con
  su nombre, propósito y estado, y nunca ve un token ni una firma.
- **AC-13:** Dado un evento presencial marcado en los dos números, cuando una persona se inscribe por uno y luego
  escribe al otro, entonces:
  - sigue siendo una sola inscripción con un solo pase (QR); ya existe la regla `uq_asistente_telefono_evento`, un
    celular por evento;
  - por el otro número puede pedir «Reenviar mi QR» y recibe el mismo pase;
  - los recordatorios le llegan solo por el número donde se inscribió;
  - en la puerta, el QR vale igual llegue por el número que llegue.
- **AC-14:** Dado un número dado de alta, cuando el equipo pulsa «Comprobar conexión», entonces ve cada punto de la
  revisión (token, app suscrita, en la nube, calidad, plantillas, último aviso) en verde o rojo, con el paso que falta.
  - Si falla el token, la app suscrita o «en la nube», el número no pasa a `ACTIVO` y no contesta.
  - Si solo faltan plantillas, contesta los chats, pero el pase y los recordatorios quedan pendientes (AC-06).

## Casos límite y errores

- **Datos vacíos o inválidos:**
  - un evento sin ningún número no se puede guardar;
  - `MARCA` sin guía no se puede activar;
  - el número debe estar en formato internacional.
- **Usuario sin permisos:** dar de alta números y cambiar su propósito es solo del administrador y queda auditado:
  quién, cuándo, antes y después, sin secretos.
- **Recarga, reintento o doble envío:**
  - el aviso duplicado de Meta se descarta como hoy, por número;
  - el alta repetida del mismo `phone_number_id` se rechaza.
- **La misma persona escribe a los dos números.** Son dos conversaciones separadas. En el CRM sigue siendo la misma
  persona, con sus inscripciones de cada evento.
- **Un evento cambia de número con inscritos.** Los inscritos siguen recibiendo del número donde se inscribieron. Lo
  nuevo (enlaces y menú) usa el número nuevo. Los recorridos abiertos en el número anterior se cierran con el motivo
  `CAMBIO_DE_NUMERO`.
- **Calidad baja o número bloqueado por Meta.** El número pasa a `PAUSADO`, el equipo recibe aviso y nada se desvía al
  otro número.
- **Postulantes.** Si un postulante le escribe al número de Kelin, el bot lo atiende como a cualquier persona, con el
  propósito del número. El flujo de postulantes no cambia.

## Datos y compatibilidad

**Información que debe guardarse** (todo con migraciones solo aditivas):
- **Bot**, por número: nombre visible, propósito, bienvenida, guía, estado, si es principal y, si tiene, la referencia
  a su credencial. La credencial es el nombre de una variable del servidor, nunca el secreto.
- **CRM:** qué números atienden cada evento.
  - Una inscripción por chat ya guarda su cuenta en `conversacion_operacion.account_id` y `conversacion_vinculo`; de ahí
    sale el número de envío.
  - Una inscripción por la landing no tiene cuenta, así que usa el primer número del evento.

**Comportamiento para registros existentes:**
- el número actual queda como principal, con propósito `EVENTOS`;
- todos los eventos quedan asignados a él.

**Restricciones de compatibilidad:**
- el contrato de publicaciones entre CRM y bot gana un campo opcional con los números del evento; si falta, el evento
  es solo del principal;
- con un solo número, todo se comporta igual que hoy;
- se mantienen el principio V (cada sistema es dueño de lo suyo) y el OpenAPI en `contracts/`.

## Verificación

**Actor y datos de prueba:**
- dos números falsos en el canal de prueba: «Renaser» (principal) y «Kelin Merma»;
- el evento de Kelin, de pago, y uno de Renaser, gratuito;
- en Meta real, solo después de conectar el número y con el OK de Ricardo.

**E2E que quedan repetibles en headless:**
- HTTP bot ↔ CRM con webhooks firmados a los dos números: AC-01 a AC-07;
- Playwright: formulario del evento con números, Ajustes, filtro de la Bandeja y exportación por número, a 1280 × 800
  y 390 × 844 (AC-08 a AC-12);
- evals de DeepSeek: propósito `MARCA` y que no se filtre otro evento (AC-02 y AC-04).

**Riesgos que QA debe explorar con Chrome visible:**
- que ningún texto del bot nombre el evento del otro número;
- los enlaces a WhatsApp en la landing en un celular.

**Lo que quiero comprobar personalmente:**
- escribir desde mi celular al 969 485 100 y al número de Renaser;
- ver que cada uno ofrece lo suyo;
- inscribirme al evento de Kelin y recibir la entrada desde el número de Kelin.

## Dependencias y dudas

**Requiere:**
- en Meta, completar el camino A o B (research.md R2) y que `deploy/revisar-numeros-meta.sh` muestre el número como
  alcanzable;
- las plantillas de recordatorio, entrada y pago aprobadas en la cuenta de WhatsApp de Kelin;
- la guía de la marca de Kelin (servicios, preguntas frecuentes), escrita por ella o por el equipo.

**Decisiones pendientes:**
1. **Camino en Meta:** ¿A (Kelin comparte su cuenta con Renaser y la app pide acceso avanzado) o B (app en el
   portafolio de Kelin, más rápido)? Depende de la fecha del evento de Kelin y de si la app de Renaser ya tiene acceso
   avanzado o el portafolio de Renaser está verificado.
2. **El 969 485 100 hoy:** ¿se usa en la app WhatsApp Business de un celular, o ya está en la nube de Meta? El script
   lo muestra en `plataforma`.
3. **Evento de Kelin en el número de Renaser:** ¿solo en el de Kelin o en los dos? Las dos formas funcionan porque
   cada evento elige sus números (AC-13), y no pasa nada si se cambia después.
