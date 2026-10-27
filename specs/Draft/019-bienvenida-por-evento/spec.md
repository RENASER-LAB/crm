# Bienvenida por evento al confirmarse la inscripción

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario
puede habilitar la versión revisada mediante `/harness ready <ruta-spec>` y la
confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.
El controlador cambia el estado; no marcarla lista manualmente. Esta autorización
no inicia un trabajo ni sustituye la aprobación de la entrega después del QA.
Antes de iniciar un trabajo, si se modifica una spec ya autorizada, devolverla a
borrador con `spec-draft` y solicitar una nueva autorización.

**Fecha:** 26/10/2026 · **Dueño:** Ricardo · **Depende de:** specs 017 y 018

## Objetivo

Lo que recibe una persona apenas queda confirmada (al pagar en un evento de pago, o al confirmar en uno gratuito)
**cambia por evento**: en uno es un video, en otro una imagen y un texto, en otro solo una felicitación. El equipo
lo arma en la consola sin pedirle nada a un desarrollador, y el envío es resistente a fallas: nunca se pierde,
nunca se duplica y nunca sale a destiempo.

## Contexto

- Hoy, al confirmarse:
  - sale la entrada con QR (plantilla) y se programan recordatorios, ubicación y encuesta (spec 017);
  - los recorridos (spec 012) tienen el paso `PAGO_CONFIRMADO`, pero por regla **no escriben solos**: esperan a que
    la persona escriba.
- No hay una bienvenida configurable por evento con imagen o video.
- WhatsApp solo permite mensajes libres (texto, imagen, video, documento) dentro de las 24 h desde el último mensaje
  de la persona. Fuera de esa ventana, solo plantillas aprobadas por Meta (que pueden llevar una imagen o un video
  de encabezado).

## Alcance

- Incluye:
  1. **Bienvenida por campaña**, con el evento como respaldo: de 1 a 5 pasos en orden. Cada paso es un `TEXTO`,
     una `IMAGEN`, un `VIDEO` o un `DOCUMENTO` (con texto al pie opcional), y **una plantilla de respaldo
     opcional** para cuando la ventana de 24 h está cerrada.
  2. **Disparo:** `AsistenteConfirmado`, que cubre pagar (017/018/Hotmart) y confirmar en un gratuito. Sin
     bienvenida configurada, no pasa nada distinto a hoy.
  3. **Envío por la agenda que ya existe** (`envio_programado` + `EnvioWorker`), con lo que ya garantiza:
     - reintentos;
     - una sola fila por persona, día y paso, así que **no se duplica**;
     - baja y supresión, y el tope diario;
     - el día que ya terminó no genera nada (017).
  4. **Ventana de 24 h:**
     - abierta, sale el mensaje libre con su archivo;
     - cerrada, sale la plantilla de respaldo;
     - sin plantilla de respaldo, el paso queda `SUPRIMIDO` con el motivo `VENTANA_CERRADA_SIN_PLANTILLA`, se
       audita y no frena los demás pasos.
  5. **Archivos** (imagen, video, documento) en el almacén que ya usan las campañas (disco o S3).
     - Se validan el tipo y el tamaño al subirlos, con los límites de WhatsApp: imagen 5 MB, video 16 MB y
       documento 100 MB.
     - Si el archivo falta al enviar, ese paso falla con su motivo y los demás siguen.
  6. **Consola:** en la campaña, la sección «Al confirmarse» (agregar, ordenar, quitar pasos, subir el archivo,
     vista previa y elegir la plantilla de respaldo); en el evento, la misma sección como valor por defecto.
- Queda fuera: bienvenidas distintas por día del evento; mensajes con botones (van por los recorridos de la 012).

## Criterios de aceptación (todos con evento de pago y gratuito)

- AC-01: Dada una campaña de pago con bienvenida «video + texto», cuando la persona paga (simulador u Hotmart),
  entonces dentro de la ventana le llegan el video y el texto, en ese orden y una sola vez, además de la entrada.
- AC-02: Dada una campaña gratuita con bienvenida «imagen + felicitación», cuando la persona confirma, entonces le
  llegan la imagen y el texto.
- AC-03: Dado un evento con bienvenida y una campaña sin la suya, cuando alguien de esa campaña confirma, entonces
  recibe la del evento.
- AC-04: Dada la ventana de 24 h cerrada y un paso con plantilla de respaldo aprobada, cuando se confirma, entonces
  sale la plantilla. Sin plantilla, el paso queda `SUPRIMIDO` con su motivo y el siguiente sale igual.
- AC-05: Dado un aviso de pago repetido o una confirmación repetida, cuando llega otra vez, entonces la bienvenida no
  se repite.
- AC-06: Dado que el envío del video falla (el canal responde error), cuando el worker reintenta, entonces sale en un
  reintento; agotados los reintentos queda `FALLIDO` con su motivo, y el texto siguiente sale igual.
- AC-07: Dado un evento que ya terminó, cuando alguien confirma tarde, entonces no recibe bienvenida (como los
  recordatorios, 017).
- AC-08: Dada una persona de baja, cuando se confirma, entonces no recibe nada.
- AC-09: Dado un archivo de más de 16 MB, cuando se sube como video, entonces la consola lo rechaza antes de guardar.
- AC-10: Dada una campaña sin bienvenida ni evento con bienvenida, cuando se confirma, entonces todo sigue igual que
  hoy.

## Verificación

- IT de cada AC con el canal grabador (`GatewayGrabador`), la agenda leyendo el dominio y el despachador real.
- e2e:
  - bot ↔ CRM por HTTP: pagar con el simulador y ver la bienvenida en el canal falso;
  - Playwright: armar la bienvenida en la consola y verla en la vista previa.
- Escenarios con DeepSeek, porque cambia lo que la persona recibe del bot.

## Decisiones (26/10/2026)

- **D1, orden:** lo elige el equipo en cada bienvenida, con la opción «Antes de la entrada» (por defecto) o
  «Después de la entrada». Se implementa como el desfase (offset) de los pasos respecto del envío de la entrada.
- **D2, nivel, verificado en el código:**
  - un **evento tiene varias campañas** (`campana.evento_id` es obligatorio y el nombre es único dentro del
    evento), y una campaña puede quedarse con algunos de los días del evento (`campana_dia`);
  - el flujo de conversación ya es **por campaña** (spec 012, `recorrido_version` por `campana_id`), y la persona
    sabe de qué campaña vino (`campana_atribucion`);
  - la bienvenida sigue el mismo criterio: **cada campaña tiene la suya y el evento es el respaldo**. Sin campaña
    atribuida (por ejemplo, inscrito por el menú del bot), se usa la del evento.
