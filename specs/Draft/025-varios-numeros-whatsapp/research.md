# Investigación: varios números de WhatsApp en un solo bot (spec 025)

Fecha: 30/10/2026. Caso que la motiva: el número **+51 969 485 100** de Kelin Merma. Está en el portafolio comercial de
Kelin, que ya pasó la verificación de negocio de Meta, y no en el de Renaser.

## R1. Un bot con varios números, otro servidor o una copia de la lógica

**Decisión:** un solo bot que atiende varios números. Cada número tiene su propósito, sus eventos y, si hace falta, sus
credenciales.

**Por qué:**
- **Es el patrón más común en otros casos.**
  - Las integraciones con varios clientes usan una sola app de Meta y una sola URL de webhook.
  - Cada aviso de Meta trae `metadata.phone_number_id`; con él se busca la configuración del número y se rechaza uno
    desconocido.
  - Las credenciales se resuelven por número, con las globales por defecto.
  - Fuentes: [bot con varias empresas en un solo backend](https://pub.towardsai.net/building-a-production-multi-tenant-whatsapp-ai-bot-one-backend-three-businesses-87de9a5fcc7b),
    [texhub/whatsapp-cloud-api](https://packagist.org/packages/texhub/whatsapp-cloud-api) y
    [callcocam/laravel-whatsapp-cloud](https://packagist.org/packages/callcocam/laravel-whatsapp-cloud).
- **El código ya está hecho así a medias.**
  - El bot guarda cada número como una `cuenta_canal`, buscada por `phone_number_id` (`infraestructura/postgres.py`,
    `ingresar`).
  - Ya van por cuenta las conversaciones, las identidades, el calendario de contacto, los recorridos y las plantillas
    (`005`, `019`).
  - Un número no registrado se rechaza con 403 `cuenta_no_autorizada`.
- **Otro servidor duplicaría todo.**
  - Dos procesos en una instancia que ya va justa de memoria.
  - Dos bases, cada arreglo dos veces y el CRM conectado a dos bots.
  - La persona que le escribe a los dos números quedaría partida.
- **Copiar la lógica y personalizarla** se separa del original en semanas; es la peor opción.

**Lo que falta, verificado en el código** (es lo que hace que la información se cruce):
- **Bot, catálogo por ámbito y no por número.**
  - `publicacion_crm` tiene `UNIQUE(ambito,event_id)`.
  - `dominio/menu.py::_eventos` lista **todos** los eventos publicados.
  - El número de Kelin ofrecería los eventos de Renaser y al revés.
- **Bot, un solo token y una sola firma.** Hay un token de Meta (`CONVERSATION_META_TOKEN` = `WHATSAPP_TOKEN`) y un
  secreto de firma (`meta_app_secret`).
- **CRM, un número para enviar.** `RuteoDeEnvios` dice: «hoy el CRM tiene uno solo».
- **CRM, una cuenta en la Bandeja** (`BandejaPropiedades.cuentaId`).
- **CRM, un número en los enlaces.** Las landings (`MontadorLanding.whatsappNumero`) y el puente de redes
  (`PuenteWhatsApp`, `CONVERSATION_WHATSAPP_NUMERO`) usan uno solo.
- **Antecedente propio:** la spec 016 ya resolvió el mismo problema para Instagram y Facebook.
  - Propósito por cuenta: `EVENTO` + campaña, `GENERICO`, `SOLO_ENLACE`, `HUMANO`, `NINGUNO`.
  - Regla FR-010: «todo lo que el bot ve se limita a esa campaña».
  - Se reutiliza esa idea en lugar de inventar otra.

## R2. Cómo conecta Renaser un número que es de otro portafolio

| Camino | Qué es | A favor | En contra |
|---|---|---|---|
| **A. Socio** (recomendado) | Kelin comparte con Renaser su cuenta de WhatsApp y su cuenta de mensajería con «Asignar socio», usando el ID del portafolio de Renaser. La app de Renaser se suscribe a los avisos de esa cuenta. | Una app, un token y un webhook. Kelin sigue siendo dueña y puede retirar el acceso. Sirve igual para Darren y otros. | La app de Renaser necesita **acceso avanzado** (revisión de la app por Meta, R3). |
| **B. App en el portafolio de Kelin** | Desde el portafolio de Kelin se crea una app y un usuario del sistema. Su webhook apunta a nuestro bot y el bot usa token y firma propios para ese número. | Sin revisión de Meta: es la propia empresa usando sus datos. Más rápido. | Un token y un secreto más por cada profesional. Ricardo necesita ser administrador del portafolio de Kelin. |
| C. Migrar el número a Renaser | Se mueve el número a una cuenta de WhatsApp de Renaser. | Nada que revisar. | Kelin pierde la propiedad de su número de marca, y su verificación no se aprovecha. |
| D. Registro integrado (Embedded Signup) | Renaser se vuelve proveedor de tecnología y cada profesional conecta su número con un botón. | Es lo que usan las plataformas grandes. | Revisión de Meta más verificación como proveedor, y la v2 ya caducó el 15/10/2026. Es demasiado para dos o tres números. |

Fuentes:
- [Cuentas de WhatsApp Business: compartir con un socio](https://developers.facebook.com/documentation/business-messaging/whatsapp/whatsapp-business-accounts).
  Dice que la mensajería «no funciona salvo que el socio tenga acceso a ambas».
- [Tokens de acceso](https://developers.facebook.com/documentation/business-messaging/whatsapp/access-tokens). Un usuario
  administrador del sistema alcanza todas las cuentas «propias o compartidas con» el portafolio.
- [Registro integrado](https://developers.facebook.com/documentation/business-messaging/whatsapp/embedded-signup/overview/)
  y [cómo dar de alta clientes como proveedor de tecnología](https://developers.facebook.com/documentation/business-messaging/whatsapp/embedded-signup/onboarding-customers-as-a-tech-provider).

**Decisión:** A es el camino final y B, el puente si la fecha del evento no permite esperar la revisión. El código
admite los dos porque las credenciales por número son opcionales (FR-004). Ni C ni D.

## R3. Acceso avanzado

- La app que usa `whatsapp_business_management` en cuentas de **otra** empresa necesita acceso avanzado; sin él, Meta
  responde con el error 200. Fuente: [permisos](https://developers.facebook.com/documentation/business-messaging/whatsapp/permissions).
- Para `whatsapp_business_messaging` aplica la regla general: una app que usan otras empresas pasa la revisión de la app.
  Fuente: [revisión de la app](https://developers.facebook.com/documentation/business-messaging/whatsapp/solution-providers/app-review).
- **Caso similar:** sin acceso avanzado, solo llegan los avisos del número propio del administrador. Fuente:
  [hilo de la comunidad de 3CX](https://www.3cx.com/community/threads/whatsapp-business-messages-only-arrive-from-the-admins-own-number-%E2%80%94-advanced-access-granted-still-broken.137888/).
  Ese hilo también muestra que el token debe incluir el permiso aunque ya se tenga el acceso.
- **Pendiente de confirmar:**
  - si la app de Renaser ya tiene acceso avanzado; se ve en el panel de la app, en «Revisión de la app → Permisos y
    funciones»;
  - si el portafolio de Renaser está verificado, porque la revisión lo exige.

## R4. Avisos de Meta (webhooks)

- Los avisos de un número llegan a la app que está suscrita a su cuenta de WhatsApp (`POST /{waba}/subscribed_apps`).
- Se puede cambiar la URL de aviso por cuenta (`override_callback_uri`) o por número. Meta busca primero la del número,
  luego la de la cuenta y por último la de la app.
- Para el camino A no hace falta cambiar ninguna URL: basta con suscribir la app y usar la URL que ya existe.
- Fuente: [cambiar la URL de aviso](https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/override/).

## R5. Límites de mensajes y plantillas

- Desde el 7/10/2025 el límite de conversaciones que inicia la empresa es **por portafolio**, no por número. Un número
  nuevo hereda el límite de su portafolio.
  - El número de Kelin usa el límite **del portafolio de Kelin**, no el de Renaser.
  - Fuentes: [respond.io](https://respond.io/help/whatsapp/whatsapp-messaging-limits) y
    [DoubleTick](https://learn.doubletick.io/whatsapp-business-api/upcoming-changes-to-whatsapp-messaging-limits-effective-october-7-2025).
- Las plantillas son **de cada cuenta de WhatsApp**. Las de Renaser (recordatorios, entradas, pago) no existen en la de
  Kelin: hay que crearlas y aprobarlas ahí.
  - El bot ya guarda las plantillas por `cuenta_id` (`005`).
  - Una plantilla que falta **no se manda desde el otro número** (FR-010).
- Las conversaciones del número de Kelin se pagan con el método de pago de su cuenta de WhatsApp. Renaser no es
  proveedor de soluciones de Meta, así que no tiene una línea de crédito que compartirle.

## R6. Prueba previa a la spec

`deploy/revisar-numeros-meta.sh` es de solo lectura y corre en la instancia por SSM sin mostrar el token. Responde:
- qué cuentas de WhatsApp y qué números alcanza hoy el token del bot;
- quién es el dueño de cada cuenta y qué apps están suscritas;
- si aparece el 969485100;
- su `platform_type`, que dice si ya usa la nube o sigue en la app del celular.

El resultado confirma en qué paso del camino A o B estamos.

**Primera corrida (30/10/2026):**
- **Lo que atiende hoy el bot:** un solo número, el +51 928 439 930 (`phone_number_id` 1366089443247760, nombre «Renaser
  Lab», calidad GREEN, `CLOUD_API`).
- **Su cuenta de WhatsApp:** 1895731004722615, «Renaser Alto Rendimiento», del portafolio Renaser Lab. La única app
  suscrita a sus avisos es «Renaser Lab CRM» (1455496459751864).
- **El token:** de usuario del sistema, sin vencimiento. Sus permisos de WhatsApp no traen una lista de cuentas, así que
  vale para todas las del portafolio.
- **Resultado:** el 969 485 100 **no** aparece.

La segunda versión del script también lista las cuentas que otros portafolios comparten con Renaser Lab y el estado
de verificación del portafolio. Sin eso, una cuenta que Kelin ya hubiera compartido no se habría visto.

## R7. Coexistencia: Kelin sigue usando su celular con el mismo número

Pregunta de Ricardo (30/10): ¿Kelin podrá seguir usando su WhatsApp normal en el celular, sin miedo a un baneo, mientras
el bot atiende por la API?

**Sí. Meta lo permite oficialmente con la «coexistencia»: la app WhatsApp Business y la API en el mismo número.**
Fuente: [Onboard WhatsApp Business app users](https://developers.facebook.com/documentation/business-messaging/whatsapp/embedded-signup/onboarding-business-app-users/).

**Cómo funciona:**
- Lo que Kelin escribe desde su celular nos llega como aviso `smb_message_echoes`.
- Lo que escribe el bot aparece en su celular.
- Se pueden traer hasta 6 meses de chats anteriores (aviso `history`), si ella lo acepta. Hay 24 h para hacerlo después
  de conectar.

**Requisitos:**
- **El número debe estar en la app WhatsApp Business**, versión 2.24.17 o posterior; no en el WhatsApp personal. Si
  hoy está en el personal, primero se pasa a la app Business en el mismo celular.
- **Solo se conecta mediante el registro integrado de un proveedor de tecnología o socio de soluciones.** Meta dice:
  «You must already be a Solution Partner or Tech Provider».
  - Los caminos A (compartir la cuenta) y B (app en el portafolio de Kelin) **no** dan coexistencia: con ellos el
    número queda solo en la API y deja de funcionar en la app.
  - Para coexistencia, Renaser Lab tiene que ser **proveedor de tecnología**: negocio verificado, revisión de la app con
    acceso avanzado y el botón de registro integrado (v4) en la consola.
  - Usar un proveedor externo de WhatsApp contradice la constitución, que pide «Cloud API por HTTP directo, sin SDK de
    terceros».

**Límites en el celular de Kelin, según Meta:**
- Los grupos no se sincronizan con nosotros, aunque en su celular siguen igual.
- En chats 1 a 1 se desactivan los mensajes temporales, los de «ver una vez» y la ubicación en tiempo real.
- Las listas de difusión quedan solo de lectura.
- WhatsApp Web y Escritorio se desvinculan al conectar y se pueden volver a vincular.
- El tope es de 20 mensajes por segundo; para nosotros sobra.
- Lo que Kelin manda desde la app es gratis y no abre la ventana de 24 h de la API.
- **Si su celular está inactivo unos 14 días, Meta desconecta la coexistencia** (`PRIMARY_INACTIVITY`). No es un baneo,
  pero hay que reconectar.
- Meta avisa de una desconexión con `account_offboarded` (y `account_reconnected` al volver).

**Riesgo de baneo:**
- Usar la API oficial, con o sin coexistencia, no causa baneos.
- Lo que banea es la automatización no oficial (bots sobre WhatsApp Web, como Baileys o whatsapp-web.js) y el spam:
  bloqueos y reportes, o escribir a gente que no dio su permiso.
- Nuestro bot solo responde a quien escribe primero, y envía plantillas solo a inscritos que dieron su consentimiento
  (principio I).
- La desconexión «por cumplimiento» (`ACCOUNT_DISCONNECTED`) existe, pero sale de violar políticas, no de usar la
  coexistencia.

**Lo que cambia en el diseño si se elige coexistencia:**
1. **Kelin y el bot no contestan a la vez.** Cuando llega un `smb_message_echoes` en un chat, el bot se aparta: la
   conversación pasa a `TOMADA` por una persona, con el mecanismo de atención humana que ya existe, hasta que el chat
   quede inactivo o la devuelvan.
2. **En la Bandeja se ven los mensajes de su celular**, marcados como «desde el celular».
3. **`account_offboarded` pausa el número** y avisa en «Comprobar conexión».
4. **El alta del número es un botón «Conectar número»** con el registro integrado de Meta, en lugar del paso manual de
   los caminos A y B.
5. **El historial de 6 meses es opcional.** Ya existe la importación de historial (migración `023_historial_importado`).

**La alternativa sin coexistencia** es poner el número solo en la API (camino A o B). Kelin contestaría desde la
Bandeja del CRM en el navegador de su celular, que ya se adapta a 390 × 844, pero perdería la app en ese número.

## R8. Formato de los avisos y del registro integrado (coexistencia)

Fuente: [Onboard WhatsApp Business app users](https://developers.facebook.com/documentation/business-messaging/whatsapp/embedded-signup/onboarding-business-app-users/).

**Eco del celular.** El dueño escribe desde su app y llega este aviso:
- `field: "smb_message_echoes"`, con `value.metadata.phone_number_id`;
- `value.message_echoes[]`, con `from` (el número del negocio), `to` (la persona), `id`, `timestamp`, `type` y `text`;
- `entry[].id` es la cuenta de WhatsApp (WABA).

**Ciclo de vida.** Llega como `field: "account_update"` con `value.event`:
- `ACCOUNT_OFFBOARDED` y `ACCOUNT_RECONNECTED`: la cuenta de WhatsApp está en `entry[].id`.
- `PARTNER_REMOVED`: la cuenta está en `value.waba_info.waba_id`, y el motivo en `disconnection_info.reason`, por
  ejemplo `PRIMARY_INACTIVITY`.

**Registro integrado.**
- Para coexistencia se lanza con `extras.featureType = "whatsapp_business_app_onboarding"`. En la v5 viene encendido
  por defecto.
- La ventana devuelve el evento `FINISH_WHATSAPP_BUSINESS_APP_ONBOARDING` con `data.waba_id`, y además un `code`.
- El servidor cambia el `code` por el token del negocio: `GET /oauth/access_token?client_id&client_secret&code`.

**Pasos después de conectar:**
- **no** se llama `/register`, porque el número ya está registrado;
- se suscribe la app a la cuenta: `POST /{waba_id}/subscribed_apps`, con el token del negocio;
- se leen los números con `GET /{waba_id}/phone_numbers`, pidiendo además `is_on_biz_app` y `platform_type`.

## R9. Dónde se guarda el token de cada número

**Decisión:** en `cuenta_canal.token_cifrado` (bytea), cifrado con AES-GCM de `cryptography`, que ya es dependencia del
bot.
- La clave es `CONVERSATION_CLAVE_TOKENS`, 32 bytes en base64. El despliegue la genera si falta, como hace con
  `META_WEBHOOK_VERIFY_TOKEN` en `deploy/desplegar.remoto.sh`.
- Si se pierde la clave, hay que reconectar el número; el `.env` ya entra en el respaldo.
- El número principal sigue con el token global (`WHATSAPP_TOKEN`) y su columna queda vacía.

**Alternativas descartadas:**
- **Una variable de entorno por número:** el registro integrado entrega el token en el momento y no hay quién lo copie a
  mano.
- **`pgcrypto` en Postgres:** la clave viajaría en cada consulta.

## R10. Catálogo por número sin tocar el feed por ámbito

**Decisión:** el CRM publica en cada EVENTO `facts.numeros = [{cuenta_id, numero, nombre}]`, en el orden elegido. El
bot recorta lo que ve cada turno al cargar las publicaciones (`workers/cola.py`), con una función nueva
`recortar_a_numero` en el estilo de `recortar_a_campana` de la spec 016.

**Reglas:**
- un EVENTO queda si su lista incluye la cuenta del turno, o si no tiene lista y la cuenta es la principal;
- una CAMPAÑA y sus recorridos quedan si queda su evento;
- lo que no tiene evento (las preguntas frecuentes generales) queda solo en el número principal, porque es de Renaser.

**Redirección:** antes de recortar se arma el mapa `código de campaña → número que la atiende` con lo que se va a
quitar. Así el bot puede redirigir (AC-04) sin volver a leer la tabla.

**Por qué:**
- cambiar los números de un evento cambia su contenido y crea una revisión nueva, que el bot ya sabe aplicar;
- no hace falta separar el feed ni los cursores por cuenta.

**Alternativa descartada:** filtrar en `PublicacionesConversacion.visible()` del CRM. Las publicaciones se guardan por
ámbito, así que habría que crear retiradas por cuenta, y la redirección perdería los datos.

## R11. El bot se aparta cuando escribe el dueño

**Decisión:** columna nueva `conversacion.celular_hasta`.
- Cada eco la fija en `now() + CONVERSATION_CELULAR_PAUSA_MIN`, con 720 por defecto.
- La cola de turnos (`workers/cola.py:33`) salta las conversaciones con `celular_hasta > now()`.
- «Devolver al bot» la limpia.
- El eco se guarda como mensaje `SALIENTE`, `procedencia='VIVO'`, con `contenido.eco = true`.

**Alternativa descartada:** usar `TOMADA`. Exige un operador responsable (`dominio/atencion.py`) y la devolución
automática solo aplica a `PENDIENTE_HUMANO` sin operador. Inventar un operador «celular» ensuciaría permisos y
auditoría.

## R12. Envíos del CRM por número

**Decisión:**
- `asistente.cuenta_whatsapp_id` (V51) se llena desde el `subject_ref.account_id` de la operación `INSCRIBIR`.
- `MessagingContext` (`shared.ports`) lleva esa cuenta.
- `EnvioEjecutor` la pone en `PeticionEnvio`.
- `RuteoDeEnvios` elige la fase por cuenta. Una cuenta que no está en `renaser.conversacion.envios.numeros` se trata
  como `NUEVO`, porque los números nuevos solo existen en el bot y así hay un único despachador por número (principio V).
- Sin cuenta, se usa el primer número del evento y, si no hay, el principal de hoy.

`scheduling` y `attendee` no pueden importar `conversationclient` (Modulith), por eso la cuenta viaja por
`shared.ports`.
