# Exportar a Excel los números que le escribieron al bot

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

**Fecha:** 29/10/2026 · **Dueño:** Ricardo · **Depende de:** spec 011 (consola única), spec 012 (recorridos por campaña)

## Objetivo

Que el equipo pueda **descargar en un Excel** a todas las personas que le escribieron al bot de WhatsApp, con su
**número** y su **nombre** (cuando se conoce), para trabajarlas fuera del CRM: llamarlas, cruzarlas con otras listas o
medir cuántas llegaron de un anuncio. Se puede descargar la lista **global** (todos los chats) o **solo la de un evento**.

## Contexto

- Comportamiento actual: la consola muestra las conversaciones una por una en la Bandeja (Conversaciones) con filtros por
  estado, red, cuenta y búsqueda. No hay forma de sacar la lista completa de números, ni filtrarla por evento, ni bajarla
  a un archivo.
- Hoy el nombre de quien escribe por WhatsApp solo se conoce si lo dio en el chat (captación del bot) o al inscribirse.
  Meta manda en cada mensaje el **nombre de perfil de WhatsApp**, pero hoy no se guarda.
- Pantallas o procesos afectados: la pantalla Conversaciones de la consola (botón nuevo) y, para el nombre de perfil, la
  recepción de mensajes de WhatsApp del bot.
- Referencias: spec 011 (`specs/Draft/011-consola-unica-facil`, Bandeja), spec 012 (`specs/Draft/012-flujos-por-campana`,
  recorridos), atribución por código de campaña (V31).

## Alcance

- Incluye:
  1. Un botón **«Exportar a Excel»** en la pantalla Conversaciones.
  2. Elegir el alcance antes de descargar: **«Todos los chats»** o **un evento** de la lista de eventos.
  3. Un archivo Excel (`.xlsx`) con una hoja y dos columnas: **Número** y **Nombre**. Una fila por persona.
  4. Guardar desde ahora el **nombre de perfil de WhatsApp** que manda Meta, para que el nombre aparezca aunque la persona
     no lo haya escrito.
  5. Dejar registro de cada descarga: cuándo, qué alcance y cuántas filas.
- Queda fuera:
  - Instagram, Facebook y TikTok: no traen número de celular. Solo entran chats de WhatsApp.
  - Postulantes: sus chats no entran en ningún archivo (es un frente aparte).
  - Columnas extra (fecha, estado de inscripción, etiquetas), filtros por fecha y otros formatos (CSV, Google Sheets).
    Se pueden pedir después.
  - Importar listas de Meta (formularios de anuncios) o enviar mensajes a la lista: esta spec solo descarga.

## Comportamiento esperado

1. En Conversaciones el usuario pulsa **«Exportar a Excel»**.
2. El sistema le muestra a elegir **«Todos los chats»** o un evento (los eventos ordenados por fecha, como en el resto de la
   consola) y el botón **«Descargar»**.
3. El sistema arma la lista:
   - **Todos los chats:** toda persona que escribió al menos un mensaje al bot por WhatsApp, en cualquier número de
     WhatsApp de RENASER.
   - **Un evento:** toda persona que escribió al bot por WhatsApp **y** está relacionada con ese evento por cualquiera de
     estos caminos:
     - está inscrita en el evento (por chat o por landing);
     - llegó con el código o enlace de una campaña del evento;
     - el bot le abrió el recorrido de una campaña del evento.
4. Cada persona aparece **una sola vez**, aunque tenga varios chats o varios caminos hacia el evento. Las filas van de la
   que escribió más recientemente a la más antigua.
5. **Número:** el celular completo con código de país y `+` (por ejemplo `+51987654321`), guardado como texto para que
   Excel no lo convierta en número ni le quite el `+`.
6. **Nombre:** el mejor dato que se tenga, en este orden:
   1. el nombre con el que se inscribió (si es un evento, el de la inscripción a ese evento);
   2. el nombre que dio en el chat al bot;
   3. el nombre de su perfil de WhatsApp;
   4. vacío si no se conoce ninguno.
7. El archivo se descarga con un nombre que dice qué contiene y cuándo se sacó, por ejemplo
   `contactos-bot-todos-2026-10-29.xlsx` o `contactos-bot-arquitectura-de-la-libertad-2026-10-29.xlsx`.
8. Si el evento elegido no tiene a nadie, se avisa «Nadie de este evento le ha escrito al bot todavía» y no se descarga un
   archivo vacío.
9. Si el bot no responde, se avisa «No se pudo armar la lista, intenta en un momento» y no se descarga nada a medias.

## Referencia visual

No aplica una pantalla nueva: es un botón en la barra de Conversaciones y un panel pequeño (selector + botón) que reutiliza
los componentes existentes de la consola. Debe verse bien en escritorio y en celular (el panel ocupa el ancho de la
pantalla en celular).

## Criterios de aceptación

- AC-01: Dado que tres personas escribieron al bot por WhatsApp (una de ellas en dos chats distintos), cuando el usuario
  exporta «Todos los chats», entonces el Excel tiene exactamente 3 filas con su número `+51…` y su nombre.
- AC-02: Dado un evento con una persona inscrita por chat, otra que llegó con el código de una campaña del evento sin
  inscribirse y una tercera que solo escribió por otro evento, cuando el usuario exporta ese evento, entonces el Excel
  tiene las 2 primeras y no la tercera.
- AC-03: Dada una persona que se inscribió como «María Pérez», cuyo perfil de WhatsApp dice «Mary 🌸», cuando se exporta,
  entonces su nombre sale «María Pérez». Dada otra sin inscripción ni nombre en el chat y con perfil «Juan», sale «Juan».
  Dada una tercera sin ningún nombre, la celda queda vacía.
- AC-04: Dado un número `+51987654321`, cuando se abre el Excel, entonces la celda muestra `+51987654321` (texto), no
  `51987654321` ni `5,19877E+10`.
- AC-05: Dado un chat de postulante y un chat de Instagram, cuando se exporta «Todos los chats», entonces ninguno de los
  dos aparece.
- AC-06: Dado un evento al que nadie ha escrito, cuando el usuario lo exporta, entonces ve el aviso de lista vacía y no
  se descarga nada.
- AC-07: Dada una descarga hecha, cuando se revisa el registro, entonces figuran la fecha y hora, el alcance (todos o el
  evento) y el número de filas, sin números ni nombres.
- AC-08: Dado un mensaje de WhatsApp nuevo con nombre de perfil, cuando llega al bot, entonces ese nombre queda guardado
  para la persona y la próxima exportación lo usa; si la persona cambia su nombre de perfil, se usa el más reciente.
- AC-09: Dado el panel de exportación abierto en un celular (390 × 844), entonces el selector y el botón se ven completos
  sin desplazamiento horizontal.
- AC-10: Dados 5000 chats, cuando el usuario exporta «Todos los chats», entonces el archivo se descarga en menos de 10
  segundos.

## Casos límite y errores

- Datos vacíos o inválidos: evento sin personas → aviso, sin archivo. Número que no se puede normalizar (raro, de
  pruebas) → se exporta tal cual llegó, sin inventar el código de país.
- Usuario sin permisos: la descarga queda tras el mismo acceso de la consola; sin él no se descarga nada.
- Recarga, reintento o doble envío: cada clic genera el archivo de nuevo con los datos del momento; no se cambia nada, así
  que repetir no tiene efectos.
- Nombres con emojis, tildes o comas: se conservan tal cual (el formato Excel no tiene problemas con comas).
- Nombres que parecen fórmula (empiezan con `=`, `+`, `-`, `@`): se escriben como texto para que Excel no los ejecute.
- Una persona escribió por dos números de WhatsApp de RENASER: aparece una sola vez.
- Chats importados (historial traído de Meta) de WhatsApp: cuentan como «le escribió al bot» si tienen al menos un mensaje
  de la persona.
- La persona pidió BAJA: igual aparece en el archivo (sí escribió al bot). El archivo no autoriza escribirle: usarlo para
  campañas requiere su consentimiento, como cualquier envío.

## Datos y compatibilidad

- Información que debe guardarse: el nombre de perfil de WhatsApp de cada persona (el último que llegó) y el registro de
  cada descarga (fecha, alcance, filas). No se guarda una copia del archivo.
- Comportamiento para registros existentes: las personas que escribieron antes de esta spec salen con el nombre de su
  inscripción o del chat; el nombre de perfil solo aparece cuando vuelvan a escribir.
- Restricciones de compatibilidad: no cambia los recorridos ni ningún mensaje del bot. El único efecto en la Bandeja es
  bueno: los chats de WhatsApp sin contacto en el CRM empiezan a mostrar el nombre de perfil en vez de solo el número.
  Cambios en la base solo aditivos.

## Verificación

- Actor/rol y datos de prueba necesarios: usuario de la consola; un evento de pago y uno gratuito, cada uno con inscritos,
  personas con código de campaña sin inscribirse, una con recorrido abierto, un postulante, un chat de Instagram y una
  persona sin nombre.
- Recorridos que deben quedar como E2E repetibles en headless: mensaje de WhatsApp con perfil → bot guarda el nombre →
  exportar global y por evento (pago y gratuito) desde la consola y revisar el contenido del `.xlsx`.
- Riesgos que QA debe explorar con Chrome visible: que el archivo se abra en Excel y en Google Sheets con el `+` y las
  tildes bien; el panel en celular.
- Resultado que quiero comprobar personalmente: bajar la lista de un evento real y ver que los números y nombres
  coinciden con los chats.

## Dependencias y dudas

- Requiere: que la consola pueda pedirle al bot la lista de personas de WhatsApp (contrato nuevo entre CRM y bot).
- Decisiones tomadas por defecto (cámbialas si no van):
  - «Por evento» = inscrito, código de campaña o recorrido de una campaña del evento (no basta con haber nombrado el
    evento en el chat, porque eso no queda guardado de forma confiable).
  - Solo dos columnas, como se pidió.
  - Los postulantes nunca entran.
- Decisiones pendientes: ninguna.
