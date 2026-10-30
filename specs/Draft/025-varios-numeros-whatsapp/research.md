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
