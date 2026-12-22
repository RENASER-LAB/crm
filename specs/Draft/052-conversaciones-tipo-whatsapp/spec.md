# Conversaciones con la experiencia de WhatsApp, en computadora y celular

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

> Por decisión del usuario (16/12/2026), este trabajo no se ejecutará con el harness. La spec solo guarda
> lo acordado. El usuario autorizó empezar a programar el 16/12/2026, en el worktree `CRM-052`
> (rama `feat/052-conversaciones-whatsapp`). Nada se despliega sin su confirmación.

> **Cambio de diseño (22/12/2026).** La pantalla publicada (propuesta B) confundía a la clienta, que solo está acostumbrada a
> WhatsApp. De tres propuestas nuevas, el usuario eligió **«Un WhatsApp por número»**: capturas `C-*.png` en
> [capturas/](capturas/). Donde esta spec diga otra cosa sobre la pantalla, vale esto:
> - Primero se elige el WhatsApp (columna «Tus WhatsApp»; en el celular, la primera pantalla) y dentro solo están sus chats.
>   «Todos juntos» los reúne y ahí cada chat dice de cuál es. Instagram y Facebook son una cuenta más.
> - Quién responde lo dice una franja encima del cuadro: «Te toca responder», «Responde el bot», «Respondes tú» o «Chat
>   resuelto», con «Que siga el bot» y «Marcar resuelto». Reemplaza al interruptor «Bot / Equipo».
> - Si alguien espera en otro WhatsApp, se avisa. El menú del CRM se abre encima, con «Menú del CRM».

## Objetivo
Que el equipo atienda varios números de WhatsApp desde el CRM con la comodidad de WhatsApp, en computadora
o celular. Los números nuevos no tendrán coexistencia: no se podrán abrir en la app del teléfono, así que
esta pantalla será el único lugar donde leerlos y contestarlos.

## Contexto
- Comportamiento actual (revisado el 16/12/2026 sobre `origin/main`):
  - La lista se ordena por la creación de la conversación (`ORDER BY c.id DESC`, `dominio/bandeja.py`),
    no por el último mensaje. Un chat antiguo que vuelve a escribir no sube.
  - La lista no muestra el último mensaje ni los no leídos, y solo busca por teléfono o usuario de red.
  - Los filtros, selectores y etiquetas ocupan casi la mitad de la lista.
  - El equipo solo puede mandar texto y plantillas. No hay adjuntos, notas de voz, stickers, reacciones ni
    respuestas citadas.
  - Una reacción aparece como un mensaje aparte: «Reaccionó con 👍».
  - Los archivos que llegan ya se ven en los números de Meta (spec 048). Para YCloud está abierto el PR #150.
    Se bajan al momento y el CRM no guarda copia.
  - Para escribir hay que pulsar «Tomar». Si la persona escribe mientras se redacta, hay que volver a enviar.
  - Hay un tope de 30 mensajes por hora en cada chat (`response_limit`), contando los del equipo.
  - La pantalla consulta cada 5 segundos y no hay notificaciones con la app cerrada.
  - Los mensajes de quien oculta su teléfono con un nombre de usuario de WhatsApp se descartan
    (`_sin_numero`, `api/webhook.py`): nadie los ve.
  - Todo el equipo entra con la misma clave. No se sabe quién respondió ni se puede quitar el acceso a una
    sola persona.
  - «Conectar número» (Ajustes) solo sirve con coexistencia: abre ese registro de Meta y nunca llama a
    `/register`, el paso que activa un número sin coexistencia.
  - La consola ya es una PWA, pero se instala como «crm-ui» y abre el CRM completo.
- Pantallas o procesos afectados: módulo Conversaciones (`crm-ui/src/app/features/conversations`), su API en
  el CRM (`/api/bandeja`) y el bot (`conversation-service`).
- Referencias existentes: [varios números](../025-varios-numeros-whatsapp/spec.md). En `origin/main`: specs 048
  (ver archivos) y 049 (plantilla en el chat). La rama de trabajo debe partir de `origin/main`.
- El software migrará pronto a Rust y cambiará su frontend. Por eso no se rediseña ningún otro módulo.

## Alcance
- Incluye:
  - **Números:** cambiar entre «Todos» y cada número, con sus no leídos. Cada chat indica a qué número llegó
    y siempre se responde desde ese número.
  - **Lista:** orden por último mensaje, vista previa, hora, no leídos, fijados, archivados, silenciados,
    marcar como no leído, listas propias y etiquetas. Búsqueda por nombre, teléfono y texto de los mensajes.
  - **Chat, recibir y enviar:** texto, fotos, videos, documentos, notas de voz, stickers, ubicación, contactos,
    reacciones y respuestas citadas, con estados de enviado, entregado, leído y fallido.
  - **Chat, herramientas:** visor de fotos y videos, galería de archivos, enlaces y documentos, búsqueda dentro
    del chat, mensajes destacados, reenviar, copiar, emojis, arrastrar y pegar archivos, y borradores.
  - **Trabajo en equipo:** respuestas rápidas con «/» compartidas, notas internas, devolver al bot, marcar
    resuelta y programar mensajes dentro de la ventana de 24 horas.
  - **Bot y personas en cada número**, como hoy, con un flujo más simple: escribir ya toma el chat.
  - **Conectar números sin coexistencia** por Meta directo, desde Ajustes y sin un máximo propio en el CRM.
  - **Bases para usuarios propios**, aunque por ahora todos entren con el mismo (ver «Datos y compatibilidad»).
  - **Ficha lateral:** datos del contacto, etiquetas, eventos, seguimientos y calificación. Salen de la
    cabecera del chat, donde hoy estorban.
  - **Celular:** una pantalla a la vez (lista, chat, ficha), gestos, teclado y zonas seguras bien resueltos.
  - **PWA propia:** se instala solo el chat, a pantalla completa, con notificaciones y contador en el ícono.
  - Historial del bot anterior, exportar a Excel, e Instagram y Messenger se conservan.
- Queda fuera:
  - Lo que WhatsApp no permite por su API (tabla siguiente).
  - Llamadas y grupos en la primera versión.
  - Aplicaciones de App Store o Google Play.
  - Rediseñar otros módulos del CRM.
  - Usuarios propios, permisos por número, asignar chats a una persona y el filtro «Míos»: más adelante.
  - Crear las cuentas y verificar el negocio en Meta: lo hace el dueño de cada número.

### Límites de WhatsApp (API oficial)

| Función | ¿Se puede? | Qué haremos |
|---|---|---|
| Ver la foto de perfil del cliente | No. Meta solo entrega el nombre de perfil | Iniciales con color, o una foto que suba el equipo a la ficha |
| Escribir pasadas 24 h de su último mensaje | Solo con plantilla aprobada | Mostrar el tiempo restante y ofrecer plantillas |
| Editar o eliminar para todos un mensaje enviado | No | Ocultarlo solo en el CRM y enviar una corrección |
| Ver «en línea», última vez o «escribiendo» del cliente | No | No se muestra |
| Estados, canales, encuestas | No | Fuera |
| Grupos | Solo con cuenta oficial verificada por Meta (OBA) | Fuera de la primera versión |
| Llamadas | Solo con un límite de al menos 2000 destinatarios al día; para llamar hace falta permiso del cliente | Fuera de la primera versión |
| Archivar, fijar, silenciar, listas, etiquetas, destacados | No existen en la API | Se guardan en el CRM; el cliente no lo nota |
| Usar el mismo número en la app del celular | No, sin coexistencia | El CRM es la única bandeja |
| Traer los chats que el número ya tenía | No, sin coexistencia | Respaldarlos antes de migrar un número en uso |

Tamaños máximos: foto 5 MB, video y audio 16 MB, documento 100 MB, sticker 100 KB (animado 500 KB).

**Costo.** Desde el 01/10/2026 Meta cobra también las respuestas normales dentro de las 24 horas. Cada número
tiene 1000 gratis al mes, contando las del bot. Sin método de pago, Meta deja de entregarlas al pasar ese tope.
La tarifa para Perú está por confirmar en la lista oficial.

**Cantidad.** Un portafolio de Meta empieza con 2 números como máximo y sube a 20 al verificar el negocio.

Fuentes de Meta, consultadas el 16/12/2026:
[precios](https://developers.facebook.com/documentation/business-messaging/whatsapp/pricing),
[medios](https://developers.facebook.com/documentation/business-messaging/whatsapp/business-phone-numbers/media),
[mensajes](https://developers.facebook.com/documentation/business-messaging/whatsapp/messages/send-messages),
[datos que llegan](https://developers.facebook.com/documentation/business-messaging/whatsapp/reference/webhooks/whatsapp-incoming-webhook-payload),
[grupos](https://developers.facebook.com/documentation/business-messaging/whatsapp/groups/get-started/),
[llamadas](https://developers.facebook.com/documentation/business-messaging/whatsapp/calling) y
[números](https://developers.facebook.com/documentation/business-messaging/whatsapp/business-phone-numbers/phone-numbers).
Que no se pueda editar ni eliminar sale de fuentes de terceros: confirmarlo con Meta antes de implementar.

### PWA en iPhone y Android

| | Android (Chrome) | iPhone (iOS 16.4 o superior) |
|---|---|---|
| Instalar | Botón «Instalar» | Manual: Compartir → Agregar a inicio |
| Notificaciones con la app cerrada | Sí | Sí, solo si está instalada y la persona las acepta |
| Contador en el ícono | Depende del teléfono | Sí |
| Cámara, archivos y micrófono | Sí | Sí; probar el micrófono con la app instalada |
| Enviar en segundo plano lo pendiente | Sí | No: sale al volver a abrir la app |

En Windows y Mac se instala desde Chrome o Edge, o se usa en el navegador.

## Comportamiento esperado
1. Quien atiende abre Conversaciones en el CRM o la app instalada, y ve sus chats por último mensaje.
2. Arriba elige «Todos» o un número. Cada opción muestra sus no leídos y la elección se recuerda.
3. Filtra con chips cortos: Todos, No leídos, Esperan a una persona, Bot, Postulantes y sus listas.
4. Al abrir un chat se marca como leído y se llega al primer mensaje no leído.
5. Quién atiende se ve en un solo lugar del chat: «Bot», «Te espera», «Equipo» o «Resuelta». Desaparece el paso
   «Tomar»: al enviar un mensaje, el chat pasa a «Equipo» y el bot se calla. «Devolver al bot» y «Resolver»
   son las únicas acciones. Un chat en «Equipo» no vuelve solo al bot.
   Si la persona escribe en uno «Resuelta», pasa a «Te espera», como hoy.
6. Puede adjuntar desde cámara, galería o archivos, ver una vista previa y añadir texto. Puede grabar, escuchar
   y descartar una nota de voz antes de enviarla.
7. Mantener presionado un mensaje (clic derecho en computadora) abre reaccionar, responder, reenviar, copiar,
   destacar y ocultar.
8. Ventana de 24 horas, que cuenta desde el último mensaje de la persona:
   - Desde 2 horas antes del cierre se avisa cuánto tiempo queda.
   - Al cerrarse, el cuadro de texto se reemplaza por el motivo y el botón «Elegir plantilla». No se espera a que
     falle el envío.
   - Si se cierra mientras alguien redacta, el texto queda como borrador y vuelve al abrirse la ventana.
   - Si WhatsApp rechaza un envío hecho en el límite, el mensaje queda como «No salió», con el motivo y la opción
     de plantilla.
   - Enviar una plantilla no abre la ventana: se abre cuando la persona responde.
   - La plantilla se puede enviar desde cualquier chat con la ventana cerrada. Hoy solo se permite si la persona
     había pedido hablar con alguien. Se siguen respetando la baja y el consentimiento.
9. Si llega un mensaje mientras redacta, el texto no se pierde ni se bloquea el envío.
10. Si no hay internet, el mensaje queda con un reloj. Si falla, muestra el motivo y «Reintentar». Nunca se
    envía dos veces.
11. Los mensajes nuevos aparecen sin recargar y llegan como notificación a quien tenga ese número activado.
12. Al tocar una notificación se abre ese chat.

## Referencia visual
- Maqueta o Artifact: [Propuestas para Conversaciones](https://claude.ai/artifact/4yqeasJguerojNUHY7AQ6B), con datos
  ficticios. Fuente local en [prototipo/](prototipo/).
  - A. Clásica: como WhatsApp; el número se cambia desde un menú.
  - B. Números a la vista: barra con un color por número; interruptor Bot o Equipo en el chat.
  - C. Por atender: lista agrupada por urgencia; ficha y acciones siempre visibles en computadora.
- Versión aprobada: **B, Números a la vista** (elegida por el usuario el 16/12/2026). A y C quedan descartadas.
- Capturas locales: [capturas/](capturas/), de la propuesta B y con datos ficticios. Las dos de 24 horas usan los
  colores de A: vale su contenido, con los colores de B.
- Pantallas y estados relevantes: lista, chat, ficha, cambio de número, adjuntos, nota de voz, menú de mensaje,
  visor, archivados, búsqueda, ventana cerrada, atendido por el bot, vacío, cargando, sin internet y envío fallido.
- Escritorio y móvil: 1440×900 y 1280×720 (lista y chat; ficha opcional), 768×1024 (lista angosta y chat),
  390×844 y 360×740 (una pantalla a la vez).
- Diseño existente: colores, tipografía y modo claro y oscuro de `crm-ui/src/styles.scss`.
- Fidelidad requerida: disposición, jerarquía e interacciones de WhatsApp. Puede adaptarse: colores e íconos. No
  se usan el nombre, el logo ni el ícono de WhatsApp como propios.

Los textos y reglas de esta spec prevalecen sobre la maqueta.

## Criterios de aceptación
- AC-01: Dado un chat antiguo, cuando la persona escribe, entonces sube al primer lugar, debajo de los fijados,
  con su vista previa y sus no leídos.
- AC-02: Dados dos números, cuando se elige uno, entonces solo se ven sus chats y la respuesta sale por él.
- AC-03: Dado un chat dentro de las 24 horas, cuando se envía una foto, un video, un PDF, una nota de voz, un
  sticker, una reacción o una respuesta citada, entonces le llega al cliente como tal y se ve igual en el chat.
- AC-04: Dada una nota de voz grabada en iPhone, Android o computadora, cuando se envía, entonces el cliente la
  recibe como nota de voz reproducible.
- AC-05: Dada una reacción del cliente, cuando llega, entonces aparece sobre su mensaje y no como uno aparte.
- AC-06: Dado un chat archivado, fijado, silenciado o en una lista, cuando se abre en otro equipo, entonces
  conserva ese estado.
- AC-07: Dada una ventana de 24 horas cerrada, cuando se abre el chat, entonces solo se pueden enviar plantillas.
- AC-08: Dado un chat que atiende el bot, cuando una persona envía un mensaje, entonces sale sin pulsar «Tomar»,
  el chat pasa a «Equipo» y el bot no contesta hasta que se lo devuelvan.
- AC-09: Dada la app instalada y cerrada en Android e iPhone, cuando llega un mensaje, entonces llega la
  notificación y al tocarla se abre ese chat.
- AC-10: Dado un celular de 360×740, cuando se usa el chat con el teclado abierto, entonces se ven el último
  mensaje y el cuadro de texto, sin desplazamiento horizontal.
- AC-11: Dado un envío sin respuesta del servidor, cuando se reintenta, entonces el cliente lo recibe una sola vez.
- AC-12: Dado un archivo recibido hace más de 30 días, cuando se abre el chat, entonces todavía se puede ver.
- AC-13: Dada una persona que oculta su teléfono, cuando escribe, entonces su chat aparece y se le puede responder.
- AC-14: Dado un número sin coexistencia, cuando se conecta desde Ajustes, entonces envía y recibe en
  Conversaciones y aparece en el selector sin cambiar código ni reiniciar servicios.
- AC-15: Dados 20 números conectados, cuando se abre el selector, entonces se puede buscar y elegir uno en
  computadora y en celular.

## Casos límite y errores
- Datos vacíos o inválidos: un archivo muy pesado o de un tipo no admitido se avisa antes de subirlo.
- Usuario sin permisos: sin sesión no se ve nada. Por ahora, quien entra ve todos los números.
- Recarga, reintento o doble envío: el borrador se conserva y cada envío tiene una clave única.
- Otros casos relevantes:
  - Dos equipos con el mismo chat abierto: ambos ven al momento lo que envía el otro. Con un usuario común no se
    puede decir quién fue.
  - Celular perdido: hay que cambiar la clave de todo el equipo, porque es compartida.
  - El tope por hora no debe cortar una conversación atendida por una persona; sigue valiendo para el bot.
  - Cliente que pidió la baja: no se le puede escribir y se explica por qué.
  - Número pausado, desconectado o sin método de pago: se avisa en ese número.
  - Tipos que la API no entrega: «Mensaje no compatible», no un globo vacío.
  - Instagram y Messenger: se oculta lo que esa red no admite.

## Datos y compatibilidad
- Información que debe guardarse:
  - Comunes al equipo: no leídos, archivados, fijados, listas, etiquetas, destacados y notas internas. Si alguien
    abre un chat, queda leído para todos.
  - Por dispositivo: borradores, silenciados, número elegido y notificaciones.
  - Base para usuarios propios: cada envío, nota y cambio guarda un autor; hoy es siempre «Consola del equipo».
    Los datos por usuario y los permisos por número se podrán añadir sin rehacer tablas ni pantallas.
  - Archivos recibidos y enviados, en un almacén privado: el identificador que entrega Meta vence a los 7 días.
- Comportamiento para registros existentes: las conversaciones se conservan y empiezan como leídas y sin archivar.
  Un archivo antiguo que Meta ya borró no se puede recuperar.
- Restricciones de compatibilidad:
  - Migraciones solo aditivas y contratos en `contracts/openapi-*.yaml`, para que el backend en Rust los pueda
    implementar sin rehacer la pantalla.
  - No cambia lo que hoy hacen el bot, los avisos de postulación ni las difusiones.
  - Las notas de voz se convierten a OGG/Opus mono en el servidor: cada navegador graba en otro formato.
  - Los archivos recibidos conservan las protecciones de la spec 048 contra contenido ejecutable.

## Verificación
- Actor/rol y datos de prueba necesarios: dos equipos con el mismo usuario, dos números y un cliente de prueba.
- Recorridos que deben quedar como E2E repetibles en headless: AC-01, AC-02, AC-05 a AC-08, AC-10 y AC-11.
- Riesgos que QA debe explorar con Chrome visible: teclado en celular, chats largos, subida con mala señal y
  cambio rápido de número.
- En teléfonos reales: AC-03, AC-04 y AC-09 con un iPhone y un Android.
- Comparación visual de QA: contra `capturas/` en 1440×900 y 390×844.
- Resultado que quiero comprobar personalmente: pendiente de que lo indique el usuario.

## Dependencias y dudas
- Requiere: negocio verificado en Meta si habrá más de 2 números, método de pago en cada cuenta de WhatsApp,
  almacén privado de archivos y un iPhone con iOS 16.4 o superior para probar.
- Antes de pasar un número que ya se usa en WhatsApp:
  1. Respaldar sus chats: no pasan al CRM.
  2. Revisar sus grupos: el número sale de ellos.
  3. Eliminar su cuenta de WhatsApp en el celular; Meta no registra un número que siga activo.
  4. Tener a mano la línea para recibir el código de verificación.
  5. Pasar primero un número de poco uso y, cuando funcione, los demás.
- Decisiones del usuario (16/12/2026):
  1. Todos los números los atienden el bot y personas, como hoy, con un flujo más simple.
  2. Por ahora un mismo usuario para todos, con bases para usuarios propios.
  3. Los números ya se usan en WhatsApp y entran por Meta directo, sin coexistencia. La cantidad no está definida:
     debe admitir varios.
  4. Llamadas y grupos quedan para después.
  5. El diseño es la propuesta B.
  6. Todavía no se agregan números. El negocio no está verificado en Meta (máximo 2 números) y sí hay método de pago.
- Decisiones pendientes: ninguna de diseño. Antes de conectar números: la lista y verificar el negocio en Meta.

## Entregas
1. **Pantalla nueva** (programada; sin desplegar): propuesta B en computadora y celular, orden por último mensaje, vista
   previa, no leídos, fijar, archivar, búsqueda, ventana de 24 horas, borradores y envío sin pulsar «Tomar».
2. **Multimedia:** adjuntos, notas de voz, stickers, reacciones, citas y copia propia de los archivos.
3. **App instalable** con notificaciones y contador.
4. **Números sin coexistencia** desde Ajustes, y personas que ocultan su teléfono.

Sin entrega asignada todavía: silenciar, listas propias, etiquetas, destacados, notas internas, reenviar, programar
mensajes, búsqueda dentro del chat y galería.

Lo que cambió en la entrega 1:
- El bot guarda las marcas del equipo (leída, fijada, archivada) en la migración `048_bandeja_marcas.sql` y las cambia con
  `PATCH /v1/conversaciones/{id}/marcas`; el CRM las ofrece en `/api/bandeja/conversaciones/{id}/marcas`. Contratos
  actualizados. Un mensaje nuevo de la persona desarchiva el chat.
- Al buscar se busca en todos los chats, también en los archivados y los de postulantes.
- La plantilla de servicio se puede mandar desde cualquier chat con la ventana cerrada.
- Los mensajes del equipo tienen su propio tope por hora (500 por chat); el del bot no cambia.
- El pase, el puntaje del coach, el origen y los enlaces del contacto pasaron a la ficha.
- «Exportar a Excel», «Historial del bot anterior» y «Más filtros» (Equipo, Resueltas, Postulantes y redes) están en el menú
  «Más opciones», junto a la luna.
- El 17/12/2026 el usuario pidió fidelidad total a la propuesta B y se corrigió la pantalla: menú del CRM en iconos y sin barra
  superior ni inferior, títulos, chips, aviso del pase como nota interna, tarjeta de 24 horas, plantillas en hoja, ficha,
  tarjeta de documento y nota de voz. Comparación en [capturas/](capturas/) (`comparacion-*.png`: diseño y pantalla).
- El motivo del pase ya no sale en la lista: se lee en el chat, en el punto donde el bot lo pasó, y en la ficha.
- Un control de calidad independiente (17/12/2026) encontró 25 puntos. Se corrigieron los 6 graves (abrir en el primer no leído
  y no soltarse del final al cargar una foto, «/» sin coincidencias, recordar el número, «atrás» con la ficha o las plantillas
  abiertas y el aviso que se quedaba tras verificar) y las diferencias visibles con el diseño.
- La segunda pasada encontró 5 puntos más, ya corregidos: «Enviar» fuera de la vista con el cuadro vacío en anchos medios, el
  hilo que saltaba al cargar mensajes anteriores, «atrás» con un menú o una foto abierta, «atrás» durante un envío, y la
  búsqueda con un número elegido, que ahora lo dice y ofrece buscar en todos.
- `no_leidas_por_cuenta` trae también `esperan`: cuántos chats esperan a una persona en cada número.
- Diferencias con el diseño que se quedan: letra mínima de 14 px, menú completo del CRM, «⋮» junto a la luna, los globos de los
  números cuentan chats y no mensajes, y «Enviar otra» y «Cambiar los datos» en las plantillas.
- Falta del comportamiento 10: sin internet el texto vuelve al cuadro con un aviso, en vez de quedar en el hilo con un reloj y
  salir solo (va con la entrega 3). «No salió» ofrece «Reintentar», pero el bot todavía no entrega el motivo exacto.

Lo que el diseño B tiene y llega con la entrega 2: adjuntar fotos y archivos desde «+» (hoy abre Plantilla y Respuestas
rápidas), stickers, micrófono, reacciones, citas, reenviar y destacar (hoy el menú del mensaje solo copia), «Subir foto» y
«Archivos del chat». Silenciar y las etiquetas de contacto siguen sin entrega.
