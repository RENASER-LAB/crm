# Enviar fotos, videos, documentos y notas de voz desde el chat

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

## Objetivo
Quien atiende los chats desde el CRM solo puede escribir texto o mandar plantillas. Para una foto, un PDF o un audio
tiene que sacar el celular. Con esto lo hace en el mismo chat, como en WhatsApp.

## Contexto
- Comportamiento actual: el CRM (`BandejaController`) reenvía la respuesta al bot; el bot la encola, un despachador la
  manda por Meta o por YCloud y queda en el historial. La bienvenida (spec 019) ya manda archivos con un enlace firmado
  del CRM que descarga Meta. Los archivos que manda la persona se ven en el chat desde la spec 048.
- Pantallas o procesos afectados: Conversaciones (cuadro para escribir, hilo y lista), cola de envío del bot y almacén de
  archivos del CRM.
- Referencias existentes: specs 019, 048, 051 y 052; `docs/16-despliegue-ec2-cli.md` §8 (S3).

## Alcance
- Incluye: chats de WhatsApp (por Meta y por YCloud): fotos, videos, documentos, audios y notas de voz; vista previa,
  arrastrar, pegar, cámara en el celular, progreso, cancelar y reintentar; verlos después en el hilo y en la lista.
- Queda fuera: Instagram, Facebook y TikTok; stickers; convertir videos.

## Comportamiento esperado
1. «+» ofrece «Fotos y videos», «Documento» y, en el celular, «Cámara», además de lo que ya había. En la computadora
   también se puede arrastrar un archivo al chat o pegarlo con Ctrl+V.
2. Lo elegido se ve grande antes de mandarlo, con un texto opcional por archivo. Se puede quitar uno, agregar otro (hasta
   10) y mandar con el botón verde. Un archivo que WhatsApp no acepta lo dice ahí, con el límite, antes de subir nada.
3. Una foto de más de 5 MB o de más de 4096 px por lado se reduce en el navegador (JPEG, respetando cómo se tomó). Una
   HEIC se convierte si el navegador puede; si no, se explica qué hacer.
4. Con el cuadro vacío, el botón de enviar es un micrófono. Un toque graba; se ven el tiempo y la onda; se puede
   borrar, pausar, escuchar, seguir y mandar. Sin permiso del micrófono se explica cómo darlo. Lo escrito no se pierde.
   Salir del chat borra la grabación y suelta el micrófono.
   La vista previa dice arriba a quién se manda («Para Marco Quispe»). «Atrás» la cierra sin salir de la página, también en
   la computadora.
5. Fotos y videos van sin marco, como en WhatsApp: la imagen llega al borde, con la hora encima; si llevan texto, va pegado debajo. El video
   se abre a pantalla completa al tocarlo. Al mandar, la burbuja sale al instante con su miniatura y su progreso. Mientras sube se puede cancelar; si falla,
   «Reintentar». Después se ve como los archivos recibidos, también al recargar.
6. En la lista: «Foto», «Video», «Nota de voz» o el nombre del documento.
7. Pasadas 24 horas no se puede: el cuadro ya lo explica y ofrece la plantilla. Si se cumplen mientras sube, el archivo
   queda en «No salió» con «Elegir plantilla» en vez de «Reintentar». En Instagram y Facebook, los botones
   nuevos no aparecen.

8. Si la persona escribe mientras salen los archivos, los demás siguen saliendo, en su orden.
9. Si WhatsApp no confirma un envío, se dice cuál y se pide mirar el celular. A los 2 minutos, debajo de ese mensaje aparece
   «Seguir sin esperar»: pregunta antes, no manda nada otra vez y deja salir lo que esperaba.

## Diseño
**Subir y mandar son dos pasos.** El navegador nunca manda un enlace.

| Paso | Quién | Qué |
|---|---|---|
| 1. Pedir permiso | `POST /api/bandeja/conversaciones/{id}/archivos` | El navegador pone el id (UUIDv7) y declara clase, nombre, tipo y peso. El CRM valida y pregunta al bot (`GET /v1/conversaciones/{id}/archivos`) si ese chat acepta archivos ahora: WhatsApp, ventana abierta, sin baja. Se anota en `chat_archivo` ligado a ese chat. |
| 2. Subir | `PUT …/archivos/{archivoId}` | Los bytes, sin multipart. Van a un archivo temporal, se comprueban peso y tipo real por los primeros bytes, y de ahí al almacén (S3 o disco), siempre por partes. |
| 3. Mandar | `POST …/mensajes` con `{"type":"archivo","archivo_id":…,"caption":…}` | El CRM comprueba que el archivo es de ese chat, lo ata a la `Idempotency-Key`, firma el enlace y le manda al bot `{"type":"media",…,"link","archivo_id","voice"}`. |
| 4. Descargar | `GET /archivos/chat/{id}?exp&firma` | Meta baja el archivo con el enlace firmado. |
| 5. Ver | `GET …/mensajes/{archivoId}/medio?archivo=true` | La consola lo pide con la misma clave que los recibidos. El CRM quita el enlace del historial y pone nombre, peso y medidas. |

- **Un solo destino, una sola vez.** El archivo queda atado a su chat en el paso 1 y a su clave de envío en el 3. Con la
  misma clave se puede repetir (el enlace es idéntico, el bot reconoce el envío). Otra clave solo vale si el bot rechazó
  la anterior: entonces es seguro que no salió. Si no, `409 archivo_ya_enviado`.
- **Tiempos.** El bot manda los archivos en una fila aparte (`Despachador(archivos=True)`): espera hasta 60 s la respuesta
  del canal, con una reserva de 90 s, sin frenar al resto. En un mismo chat se respeta el orden. Si el canal no
  contesta queda «No sabemos si llegó» y lo aclara su acuse; nunca se repite solo. El enlace vale 26 h: más que la
  ventana de 24 h, que es lo máximo que un envío puede esperar.
- **La persona escribe con algo en cola.** Si en la cola del equipo hay un archivo o un envío en duda, un mensaje entrante ya no
  la anula: sigue entera y en su orden, también los textos de antes del archivo, si el chat sigue tomado por la misma persona
  (`dominio/envio_dudoso.py`). Todo se vuelve a revisar al salir: la baja, las 24 horas, el vencimiento, el tope, otra persona
  responsable, devolver y cerrar la siguen frenando. Una cola solo de textos, sin dudas, se anula como siempre. No depende de
  la pausa del celular ni del bot de respaldo (`espera_humano_s`): esos deciden cuándo habla el bot, no qué pasa con lo del equipo.
- **Dos archivos a la vez, de chats distintos.** Dos trabajadores toman de la misma fila; en un chat, uno por vez y en orden.
- **Envío en duda (`INCIERTO`).** `POST …/mensajes/{mensajeId}/seguir`: solo un envío del equipo, con 2 minutos o más en duda y
  pedido por quien atiende. El envío sigue `INCIERTO` con el motivo `seguir_sin_esperar`: deja de frenar su chat, queda en la
  auditoría y nada se reenvía. No abre la puerta a un duplicado: el mismo archivo con otra clave se sigue rechazando y el
  aviso de WhatsApp, si llega, corrige el estado igual. El historial trae `dudoso_desde`; el bot anterior no lo trae y la
  acción no se ofrece. Los errores 131052 y 131053 de WhatsApp son rechazos definitivos: el mensaje no salió. En YCloud solo
  cuentan cuando trae ese mismo código de Meta.
- **Subidas que no avanzan.** A los 15 segundos sin recibir nada la subida pierde su turno y ya no se guarda; también si en 30
  segundos llegan menos de 32 KB. El turno se devuelve siempre; quien espera turno aguanta 20 segundos. La pantalla insiste sola.
  Vale solo para los archivos del chat: el servidor y las demás rutas esperan lo de siempre. La lectura abandonada la corta el
  servidor al minuto, como a cualquier pedido, y entonces borra su propio temporal.
- **«Atrás» mientras se graba.** No sale de la página ni borra la nota, tampoco en la computadora: la pone en pausa y pregunta.
- **Notas de voz.** El navegador graba Opus. Chrome lo guarda en WebM: se pasa a OGG en el navegador cambiando solo el
  contenedor (sin volver a codificar y sin librerías). Va con `voice: true`, que aceptan Meta y YCloud. A 20 kbps, el
  límite de 512 KB para que salga el botón de reproducir son unos 3 minutos.
- **Cuánto se guardan.** Lo que se subió y no se mandó, 24 horas. Lo mandado, mientras el chat exista en el bot: una tarea
  pregunta cada día qué chats siguen (`POST /v1/conversaciones/vigentes`) y borra los archivos de los que ya no están, a
  la segunda comprobación. Así el borrado de los datos de una persona y la retención del bot llegan también a los archivos.
- **Memoria y disco.** Nada se carga entero. Como máximo 4 subidas a la vez.

## Referencia visual
- Maqueta o Artifact: WhatsApp y WhatsApp Web, y los componentes de la spec 052.
- Pantallas y estados relevantes: menú «+», vista previa (foto, video, documento, no aceptado, varios), grabando, en pausa,
  sin permiso, subiendo, fallido, enviado; en claro y en oscuro.
- Escritorio y móvil: 1440x900, 390x844, 360x740 y 844x390 (celular en horizontal, también con el teclado abierto).
- Diseño existente: `crm-ui/src/app/features/conversations` y sus colores en `styles.scss`.
- Fidelidad requerida: que se lea como WhatsApp; puede adaptarse el detalle de cada icono.

## Criterios de aceptación
- AC-01: Dado un archivo elegido en un chat, cuando se cambia de chat, se recarga o se corta la red, entonces nunca llega a
  otra persona ni dos veces.
- AC-02: Dado un cuerpo con `link`, `media` o cabecera de archivo desde el navegador, cuando se responde, entonces 422 y el
  bot no recibe nada. Un `archivo_id` de otro chat da 404.
- AC-03: Dado un archivo cuyo contenido no es lo que dice, o que pasa el límite, cuando se sube, entonces se rechaza y no
  queda guardado.
- AC-04: Dado un documento de 100 MB, cuando se sube y se descarga, entonces no se carga entero en memoria.
- AC-05: Dado un canal que tarda 40 s, cuando manda un archivo, entonces no queda fallido ni repetido y el bot sigue
  contestando a los demás.
- AC-06: Dado un enlace con la firma cambiada o vencido, cuando se pide, entonces 404.
- AC-07: Dado el bot anterior, cuando se quiere mandar un archivo, entonces se explica que se está actualizando y no se
  sube nada.
- AC-08: Dado Chrome con el micrófono de prueba, cuando se graba y se manda, entonces sale OGG Opus de un canal.
- AC-09: Dado un archivo subido y sin mandar, cuando pasan 24 horas, entonces se borra. Dado un chat borrado en el bot,
  sus archivos se borran en la segunda comprobación.
- AC-10: Los envíos de texto, plantilla, bienvenida, material y difusión producen exactamente el mismo cuerpo que antes.
- AC-11: En 1440x900, 390x844, 360x740 y 844x390, en claro y en oscuro, los estados de la referencia visual se ven completos.
- AC-12: Dados textos y archivos en cola, cuando la persona escribe una o dos veces, entonces salen todos, una vez y en
  orden, también los textos de antes del archivo. Si pide la baja, pasan las 24 horas o el chat cambia de manos, no salen.
- AC-13: Dado un fallo de disco o del almacén al subir, cuando se arregla, entonces se puede volver a subir sin reiniciar.
- AC-14: Dado un envío en duda de 2 minutos, cuando se pulsa «Seguir sin esperar» y se confirma, entonces sale lo que
  esperaba, no se repite nada, queda en la auditoría y el chat se puede devolver al bot. No vale para envíos del bot ni de
  campañas, ni en un chat que atiende otra persona.
- AC-15: Dada una foto tomada en vertical, cuando se manda, entonces en el chat se ve en vertical.
- AC-16: Dada una subida de otro módulo con una pausa de 40 segundos, cuando sigue, entonces termina bien, como antes de esta spec.
- AC-17: Dada una nota de voz a medio grabar, cuando se pulsa «atrás» en la computadora o en el celular, entonces no se sale del
  chat ni se pierde lo grabado.

## Casos límite y errores
- Datos vacíos o inválidos: archivo vacío, sin nombre, de tipo no aceptado o video sin H.264: se dice cuál es el problema.
- Usuario sin permisos: la subida va detrás de la misma clave que el resto de `/api/bandeja`.
- Recarga, reintento o doble envío: lo que ya se pidió se comprueba con la misma clave; lo que no llegó a subir se avisa y se
  vuelve a elegir.
- Otros casos relevantes: la ventana se cierra mientras sube; la persona escribe mientras sube; se cancela a mitad.

## Datos y compatibilidad
- Información que debe guardarse: tabla `crm.chat_archivo` (V80) y los bytes en `campanas/chat/<chat>/<archivo>`.
- Comportamiento para registros existentes: no cambian.
- Restricciones de compatibilidad: migración solo aditiva; los campos nuevos del bot son opcionales y no se
  escriben cuando no se usan. El CRM se actualiza unos minutos antes que el bot (AC-07).
- El rol de la instancia puede leer y escribir en `campanas/*`, pero no borrar. Sin ese permiso, el CRM vacía el archivo
  (0 bytes) en vez de borrarlo. Conviene dar `s3:DeleteObject` sobre `campanas/chat/*`.

- **Si se vuelve al CRM anterior** (hallazgos 12 y 13 de QA, no se tocan): los chats con archivos se abren, pero la respuesta de
  la API trae el enlace firmado del archivo (solo tras la clave del panel, y vence a las 26 horas). Y ese CRM vuelve a aceptar un
  enlace escrito a mano por la API: es como funciona hoy, y se cierra al publicar esta spec.
- **Si se vuelve al bot anterior:** ese bot no conoce «Seguir sin esperar», y los chats que se soltaron así vuelven a quedar
  detenidos. No repite nada, pero lo nuevo espera hasta que llegue el aviso de WhatsApp o se vuelva a subir el bot nuevo.

## Verificación
- Actor/rol y datos de prueba necesarios: consola del equipo; API simulada; ningún número real.
- Recorridos que deben quedar como E2E repetibles en headless: foto con texto, varios, documento, no aceptado, cancelar,
  fallo y reintento, cambio de chat mientras sube, recarga, nota de voz con el micrófono de prueba, Instagram sin botones.
- Riesgos que QA debe explorar con Chrome visible: micrófono real, permiso negado, iPhone (HEIC, MOV, Safari).
- Resultado que quiero comprobar personalmente: mandar una foto, un PDF y una nota de voz a un número propio por cada
  proveedor.

## Dependencias y dudas
- Requiere: nada nuevo; reutiliza `RENASER_ARCHIVOS_SECRETO` y el almacén de campañas.
- Pendientes conocidos, que no se tocan en esta spec:
  - Si el envío en duda es **del bot**, el equipo no puede tomar el chat hasta que llegue el aviso de WhatsApp, y «Seguir sin
    esperar» no vale para él. Ya pasaba antes de esta spec. Arreglo posible: permitirlo a quien va a tomar el chat.
  - Cuatro subidas muy lentas pero vivas (unos 5 KB/s) ocupan los cuatro turnos: la quinta espera 20 segundos, la pantalla insiste
    unos 90 segundos en total y después pide reintentar.
- Decisiones pendientes: si se aceptan los videos `.MOV` del iPhone (hoy se explica que WhatsApp pide MP4).
