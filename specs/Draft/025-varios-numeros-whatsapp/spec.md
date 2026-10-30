# Varios números de WhatsApp en un solo bot, con coexistencia

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

## Objetivo

Que el mismo bot atienda más de un número de WhatsApp, y que cada dueño de número **siga usando su celular normal**
con ese mismo número. Cada número tiene sus eventos, su propósito y su bienvenida, y la información de uno nunca
aparece en otro.

**Primer caso:** el número **+51 969 485 100 de Kelin Merma**, que está en su propio portafolio, ya verificado por Meta.
- Atiende su evento, que también se promociona desde las redes de Renaser, y su marca profesional.
- Kelin sigue escribiendo desde su app WhatsApp Business. Cuando ella contesta un chat, el bot se aparta.
- El número de Renaser (+51 928 439 930) sigue como hoy.

**Decisiones tomadas por Ricardo el 30/10/2026** (detalle en [research.md](research.md)):
- **Un solo bot con varios números** (R1), en lugar de otro servidor o de una copia de la lógica.
- **Conexión por coexistencia** (R7): Renaser Lab se registra en Meta como proveedor de tecnología y conecta cada número
  con el registro integrado de Meta. Los caminos A y B de R2 quedan descartados, porque sacan el número de la app del
  celular.
- **Cada evento elige sus números al crearlo**: uno o varios, y se puede cambiar después.

## Contexto

**Comportamiento actual** (verificado en el código; detalle en research.md R1 y en plan.md):
- **Lo que el bot ya separa por número.** Cada número es una cuenta propia (`cuenta_canal`), buscada por el
  `phone_number_id` que manda Meta. Ya van por cuenta las conversaciones, las identidades, el horario de contacto, los
  recorridos y las plantillas. Un número no dado de alta se rechaza.
- **Lo que hace que se cruce la información o que solo funcione un número:**
  - el bot carga **todos** los eventos publicados en el ámbito, sea cual sea el número;
  - el bot tiene un solo token de Meta;
  - la bienvenida es un texto fijo para todos;
  - el CRM envía desde un único número y no guarda por qué número se inscribió cada persona;
  - la Bandeja y la exportación usan una sola cuenta;
  - las landings y el botón de redes a WhatsApp usan un único número
    (`renaser.campanas.whatsapp.numero`).
  - el flujo de postulantes exige que exista **exactamente un** número activo (`cuenta_ex`). Un segundo número lo
    rompería; ver «Dependencias».
- **Situación en Meta (30/10/2026, con `deploy/revisar-numeros-meta.sh`):**
  - el token del bot alcanza solo el número de Renaser, en la cuenta «Renaser Alto Rendimiento», a través de la app
    «Renaser Lab CRM»;
  - el 969 485 100 todavía no está conectado.

**Pantallas o procesos afectados:**
- Bot:
  - avisos de Meta: mensajes, ecos del celular y desconexiones;
  - catálogo, menú, recorridos e IA;
  - envíos y descarga de medios;
  - alta y estado de números.
- CRM: alta y edición de eventos, inscripciones, envíos, enlaces de landing y del puente de redes, Bandeja y
  exportación.
- Consola: formulario del evento, Ajustes (Números de WhatsApp) y Conversaciones.

**Referencias existentes:**
- spec 016 (propósito por cuenta de redes; aquí se aplica a WhatsApp);
- spec 012 (recorridos);
- spec 024 (exportar contactos, ya en producción);
- [research.md](research.md), con las fuentes de Meta.

## Alcance

**Incluye:**
1. **Conectar un número desde la consola con coexistencia.** En Ajustes → Números de WhatsApp, el botón
   «Conectar número» abre el registro integrado de Meta.
   - El dueño del número elige su cuenta y confirma en su app WhatsApp Business.
   - El bot recibe el permiso de Meta, lo cambia por el token de ese negocio y lo guarda **cifrado**.
   - Suscribe la app a los avisos de esa cuenta de WhatsApp y da de alta el número.
   - El token nunca se ve en la consola.
2. **Cada número tiene:**
   - un nombre visible, por ejemplo «Kelin Merma»;
   - el número visible, por ejemplo +51 969 485 100;
   - un propósito y un texto de bienvenida;
   - una guía de marca, si su propósito es `MARCA`;
   - un estado: `POR_CONECTAR`, `ACTIVO`, `PAUSADO` o `DESCONECTADO`.

   El número de Renaser queda como **principal**, con su token actual.
3. **«Comprobar conexión».** Revisa en Meta, solo leyendo, y muestra cada punto en verde o rojo con el paso que falta:
   - el token alcanza el número;
   - la app está suscrita;
   - el número está conectado y en coexistencia (`is_on_biz_app`, `platform_type`);
   - la calidad;
   - si están aprobadas las plantillas de pase, recordatorio y pago;
   - el último aviso recibido.
4. **El bot se aparta cuando contesta el dueño.**
   - Lo que el dueño escribe desde su celular llega como eco (`smb_message_echoes`).
   - El bot lo guarda en la conversación como mensaje «desde el celular».
   - La conversación queda «atendida desde el celular» y el bot no contesta encima.
   - Vuelve al bot 12 horas después del último mensaje del dueño (el plazo es configurable), o antes si alguien pulsa
     «Devolver al bot» en la Bandeja.
5. **Desconexiones.** Si Meta avisa que el número salió de la coexistencia (`account_offboarded`, por ejemplo tras unos
   14 días sin abrir la app), el número pasa a `DESCONECTADO`, deja de contestar y aparece la alerta. Si Meta avisa
   `account_reconnected`, vuelve a `ACTIVO`.
6. **Número por evento.** Al crear o editar un evento, el equipo marca qué números lo atienden; por defecto, el
   principal. Cada número ofrece solo sus eventos y sus campañas.
7. **Propósito por número de WhatsApp:**
   - **`EVENTOS`:** el comportamiento de hoy, limitado a los eventos del número.
   - **`MARCA`:** si la persona escribe sin código de campaña, el bot le pregunta qué busca y responde con la guía de la
     marca. Si no sabe, pasa la conversación a una persona.

   Si alguien manda el código de campaña de un evento que ese número no atiende, el bot no da datos del evento y le
   pasa el enlace al número que sí lo atiende.
8. **Enlaces a WhatsApp con el número del evento.** Las landings, los flyers y el botón de Instagram y Facebook hacia
   WhatsApp llevan al primer número del evento, con su código de campaña.
9. **Envíos del CRM desde el número correcto.**
   - Pase, recordatorios, confirmaciones de pago y demás plantillas salen del número por el que se inscribió la persona.
   - Si se inscribió por la landing, salen del primer número del evento.
   - Si la plantilla no existe en la cuenta de ese número, el envío queda pendiente con el motivo y **nunca** sale por
     otro número.
10. **Consola:**
    - la Bandeja filtra por número y muestra a qué número llegó cada chat;
    - la exportación a Excel (spec 024) se puede hacer por número.

**Queda fuera:**
- traer el historial de chats anteriores del celular (aviso `history`) y la sincronización de contactos. Se puede hacer
  en otra spec, pero solo dentro de las 24 h siguientes a conectar un número;
- conectar números que no estén en la app WhatsApp Business (números nuevos solo para la API);
- mover el número de Kelin a un portafolio de Renaser, y los caminos A y B de R2;
- cambiar los propósitos de las cuentas de Instagram y Facebook (spec 016); solo cambia el número al que lleva su
  botón;
- envíos masivos o que inicie la empresa desde el número nuevo, más allá del pase y los recordatorios de quien se
  inscribió;
- facturación en Meta;
- **postulantes**: su flujo sigue solo en el número principal y no se activa en números nuevos. El único cambio posible
  es el de «Dependencias» y requiere el OK de Ricardo.

## Comportamiento esperado

1. **Ricardo prepara Meta una sola vez.**
   - Verifica el negocio Renaser Lab.
   - Registra la app «Renaser Lab CRM» como proveedor de tecnología, con acceso avanzado a
     `whatsapp_business_management` y `whatsapp_business_messaging`.
   - Crea la configuración del registro integrado (v4, con coexistencia) y suscribe los campos de aviso `messages`,
     `smb_message_echoes` y `account_update`.
   - Los pasos están en `quickstart.md`.
2. **Kelin conecta su número.**
   - En Ajustes → Números de WhatsApp, alguien del equipo pulsa «Conectar número», con Kelin al lado o con su usuario de
     Facebook.
   - Se abre la ventana de Meta. Kelin elige su portafolio y su número, y confirma en su app WhatsApp Business con el
     código que Meta le muestra.
   - El número aparece como `POR_CONECTAR`. Cuando «Comprobar conexión» sale en verde y llega el primer aviso de Meta,
     pasa a `ACTIVO`.
   - El equipo le pone nombre, propósito, bienvenida y guía.
3. **El equipo asigna el evento.**
   - Al crear el evento de Kelin, marca «Kelin Merma» en «Números que lo atienden».
   - Los enlaces de sus campañas, landings y flyers llevan al número de Kelin.
   - Si el evento se promociona desde el Instagram de Renaser, el botón también lleva al número de Kelin.
4. **Una persona escribe al número de Kelin con el código de una campaña.**
   - El bot atiende ese evento con lo de hoy: precio, fechas, sede, grupo, inscripción y pago.
   - La Bandeja muestra «Llegó por: campaña X».
   - El pase llega desde el número de Kelin.
5. **Una persona escribe al número de Kelin sin código.** Con el propósito `MARCA`, el bot pregunta qué busca y responde
   con la guía de Kelin. Si pregunta por eventos, el menú muestra solo los eventos de ese número.
6. **Kelin contesta un chat desde su celular.** El mensaje aparece en la Bandeja como «desde el celular», y el bot deja
   de contestar en ese chat durante 12 horas o hasta que alguien pulse «Devolver al bot».
7. **Una persona escribe al número de Renaser.** El menú, la IA y los recorridos ven solo los eventos de Renaser.
8. **El CRM envía un recordatorio.** Sale del número donde se inscribió la persona. Si falta la plantilla en esa cuenta,
   queda pendiente con el motivo «Falta la plantilla en la cuenta de Kelin Merma».
9. **Algo falla con el número** (token rechazado, desconexión de la coexistencia o número pausado):
   - ese número no contesta;
   - el equipo ve la alerta en Ajustes;
   - nada se desvía al otro número.

## Referencia visual

Solo se agregan piezas al diseño que ya existe:
- **Formulario del evento:** «Números que lo atienden», con casillas.
- **Ajustes:** una tarjeta «Números de WhatsApp» con la lista, «Conectar número», «Comprobar conexión» y la edición de
  propósito, bienvenida y guía.
- **Conversaciones:** un filtro por número, una etiqueta con el número en cada chat y la marca «desde el celular» en
  los mensajes de eco.
- **Exportar a Excel:** una opción por número.

Las capturas aprobadas se agregan en la implementación. Se revisan a 1280 × 800 y a 390 × 844, sin desplazamiento
lateral.

## Criterios de aceptación

- **AC-01:** Dados dos números activos, Renaser (principal) y Kelin, y dos eventos (el de Kelin, de pago, solo en el
  número de Kelin; uno gratuito de Renaser, solo en el principal), cuando alguien escribe «hola» a cada número, entonces
  cada menú lista solo su evento.
- **AC-02:** Dado el número de Kelin con propósito `MARCA`, cuando alguien escribe sin código, entonces el bot pregunta
  qué busca y responde con la guía de Kelin, sin nombrar eventos ni precios de Renaser.
- **AC-03:** Cuando alguien envía al número de Kelin el código de su campaña, entonces se registra la atribución, el
  bot ofrece su evento y la inscripción con pago termina con el pase enviado **desde el número de Kelin**.
- **AC-04:** Cuando alguien envía al número de Kelin el código de una campaña de Renaser, entonces no recibe ningún dato
  de ese evento y recibe el enlace al número de Renaser con el código.
- **AC-05:**
  - Dado un evento de Renaser **gratuito** con inscritos por el número principal, cuando el CRM programa sus
    recordatorios, entonces salen del número principal, como hoy.
  - Dado el evento de Kelin, salen del número de Kelin.
- **AC-06:** Dada una plantilla que solo existe en la cuenta de Renaser, cuando toca enviarla a un inscrito por el número
  de Kelin, entonces no sale por ningún número y queda pendiente con el motivo visible.
- **AC-07:** Cuando llega un aviso con una firma inválida o de un número sin alta, entonces se rechaza y no se guarda
  nada.
- **AC-08:** Cuando el equipo marca «Kelin Merma» en el formulario del evento, entonces la landing, el flyer y el botón
  de Instagram hacia WhatsApp llevan a `wa.me/51969485100` con el código de la campaña.
- **AC-09:** Cuando el equipo filtra la Bandeja por número, entonces solo ve los chats de ese número, y cada chat
  muestra a qué número llegó.
- **AC-10:** Cuando el equipo exporta a Excel por número, entonces solo salen quienes le escribieron a ese número, sin
  postulantes.
- **AC-11:** Dados los eventos que existían antes del despliegue, entonces quedan en el número principal y el
  comportamiento del número de Renaser no cambia (todas las pruebas actuales siguen en verde).
- **AC-12:** Dado el equipo en Ajustes → Números de WhatsApp, a 1280 × 800 y a 390 × 844, entonces ve cada número con
  su nombre, número, propósito y estado, y nunca ve un token.
- **AC-13:** Dado un evento presencial marcado en los dos números, cuando una persona se inscribe por uno y luego
  escribe al otro, entonces:
  - sigue siendo una sola inscripción con un solo pase (QR), por la regla `uq_asistente_telefono_evento`;
  - por el otro número puede pedir «Reenviar mi QR» y recibe el mismo pase;
  - los recordatorios le llegan solo por el número donde se inscribió;
  - en la puerta, el QR vale igual.
- **AC-14:** Cuando el equipo pulsa «Comprobar conexión», entonces ve cada punto (token, app suscrita, conectado y en
  coexistencia, calidad, plantillas, último aviso) en verde o rojo, con el paso que falta.
  - Si falla el token, la app suscrita o la conexión, el número no pasa a `ACTIVO` y no contesta.
  - Si solo faltan plantillas, contesta los chats, pero el pase y los recordatorios quedan pendientes (AC-06).
- **AC-15:** Dado un chat atendido por el bot en el número de Kelin, cuando Kelin escribe en ese chat desde su celular,
  entonces:
  - su mensaje aparece en la Bandeja como «desde el celular»;
  - el bot no responde los mensajes de la persona durante las 12 horas siguientes;
  - pasado el plazo, o con «Devolver al bot», el bot vuelve a contestar.
- **AC-16:** Cuando Meta envía `account_offboarded` para el número de Kelin, entonces el número pasa a `DESCONECTADO`,
  no contesta y aparece la alerta. Con `account_reconnected`, vuelve a `ACTIVO`.
- **AC-17:** Cuando el registro integrado devuelve el permiso de Meta, entonces el bot lo cambia por el token del
  negocio, lo guarda cifrado, suscribe la app a la cuenta de WhatsApp y da de alta el número. Con un permiso inválido
  o vencido, no se crea nada y el equipo ve el motivo.

## Casos límite y errores

- **Datos vacíos o inválidos:**
  - un evento sin ningún número no se puede guardar;
  - `MARCA` sin guía no se puede activar;
  - un número ya dado de alta no se conecta dos veces.
- **Usuario sin permisos:** conectar números y cambiar su propósito es solo del administrador y queda auditado: quién,
  cuándo, antes y después, sin secretos.
- **Recarga, reintento o doble envío:**
  - el aviso duplicado de Meta se descarta como hoy;
  - el mismo eco no se guarda dos veces;
  - conectar con el mismo permiso dos veces no crea un segundo número.
- **La misma persona escribe a los dos números.** Son dos conversaciones separadas, con una sola inscripción por evento
  en el CRM.
- **Un evento cambia de número con inscritos.**
  - Los inscritos siguen recibiendo del número donde se inscribieron.
  - Los enlaces y el menú usan el número nuevo.
- **El dueño escribe desde el celular a alguien que nunca le habló al bot.** El eco crea la conversación ya «atendida
  desde el celular», y el bot no interviene.
- **Ventana de 24 h.** Lo que el dueño manda desde la app no abre la ventana de la API. El bot responde dentro de la
  ventana que abrió la persona.
- **Calidad baja o desconexión por cumplimiento.** El número pasa a `PAUSADO` o `DESCONECTADO`, el equipo recibe la
  alerta y nada se desvía.
- **Grupos de WhatsApp del dueño.** Meta no los envía; el bot no los ve.

## Datos y compatibilidad

**Información que debe guardarse** (todo con migraciones solo aditivas):
- **Bot**, en `cuenta_canal`:
  - nombre visible, número visible, propósito, bienvenida, guía;
  - estado, si es principal y `waba_id`;
  - el token del negocio **cifrado** con una clave del servidor;
  - la fecha del último aviso.

  Además, la marca «eco» en los mensajes que manda el dueño desde el celular.
- **CRM:**
  - qué números atienden cada evento, con el número visible para los enlaces;
  - por qué número se inscribió cada persona. Hoy el CRM no lo guarda.

**Comportamiento para registros existentes:**
- el número actual queda como principal, `ACTIVO`, con propósito `EVENTOS` y el token global;
- todos los eventos quedan asignados a él;
- las inscripciones anteriores, sin número, usan el principal.

**Restricciones de compatibilidad:**
- la publicación de un evento hacia el bot gana el campo opcional `numeros`; si falta, el evento es solo del principal;
- con un solo número, todo se comporta igual que hoy;
- se mantienen el principio V y el OpenAPI en `contracts/`;
- `POST /api/intake` no cambia.

## Verificación

**Actor y datos de prueba:**
- dos números falsos en el canal de prueba: «Renaser» (principal) y «Kelin Merma»;
- ecos y desconexiones simulados con avisos firmados;
- un registro integrado falso en el perfil `dev`;
- el evento de Kelin, de pago, y uno de Renaser, gratuito.

**E2E repetibles en headless:**
- HTTP bot ↔ CRM con avisos firmados: AC-01 a AC-07, AC-13, AC-15 y AC-16;
- Playwright a 1280 × 800 y 390 × 844: AC-08 a AC-12, AC-14 y AC-17;
- evals de DeepSeek: `MARCA` y que no se filtre otro evento (AC-02 y AC-04).

**Con Meta real**, solo con el OK de Ricardo: conectar el 969 485 100 y probar desde dos celulares.

**Lo que quiero comprobar personalmente:**
- escribir al 969 485 100 y al número de Renaser, y ver que cada uno ofrece lo suyo;
- que Kelin conteste desde su celular y el bot se aparte;
- inscribirme al evento de Kelin y recibir el pase desde su número.

## Dependencias y dudas

**Requiere, en Meta:**
- la verificación del negocio Renaser Lab;
- la app como proveedor de tecnología, con acceso avanzado;
- la configuración del registro integrado v4 y los campos de aviso;
- las plantillas de pase, recordatorio y pago aprobadas en la cuenta de WhatsApp de Kelin;
- que Kelin use **WhatsApp Business**, versión 2.24.17 o posterior.

**Requiere, del equipo:** la guía de la marca de Kelin.

**Decisiones pendientes:**
1. **Postulantes (necesita el OK de Ricardo).** `cuenta_ex` (`conversation-service/.../dominio/postulantes.py`) exige
   que haya un solo número activo. Con el segundo número, el flujo de postulantes devolvería 503.
   - Propuesta: cambiar solo esa consulta para que tome el número **principal**. Es una línea y no cambia nada más.
   - Sin ese OK, el número de Kelin no puede quedar `ACTIVO` en producción.
2. **¿El portafolio de Renaser Lab ya está verificado?** Si no, la verificación es lo primero en Meta.
