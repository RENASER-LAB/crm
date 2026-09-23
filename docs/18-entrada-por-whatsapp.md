# Sacar la entrada por WhatsApp

Para el grupo de WhatsApp de una campaña: el admin comparte un enlace, la persona le escribe al
bot, se inscribe en el chat y recibe su QR. Queda en el CRM igual que si usara la landing.

**Es opcional por evento y nace apagada.** Un evento solo atiende su enlace si en
`/eventos/<id>` → **Compartir** se activa «Inscripción por WhatsApp» y se guarda. Con la opción
apagada el bot se comporta como siempre, aunque alguien escriba el slug.

## El enlace

Con la opción activada, **Compartir** → **Copiar enlace de WhatsApp**. Abre el chat del bot con el texto:

    Hola, quiero mi entrada 🎟️ (renaser-alto-rendimiento-26)

Lo que va entre paréntesis es el slug del evento: así sabe el bot de qué evento se trata. Si la
persona lo borra, el mensaje lo atiende el agente como cualquier otro (y a un número desconocido
no se le contesta).

## Qué pasa según quién escribe

| Quién | Qué hace el bot |
|---|---|
| Ya inscrito en ese evento | «¡Hola de nuevo!», fecha y lugar, y su QR otra vez (el anterior se invalida) |
| Inscrito en otro evento, con consentimiento | Lo inscribe en este sin preguntar nada y le manda el QR |
| Número nuevo | Pide nombre y apellido → pide «SÍ, ACEPTO» con el texto de consentimiento y el enlace a `/privacidad` → lo inscribe y le manda el QR |
| Responde «NO» | No se guarda nada |
| Registro cerrado | «Las inscripciones ya cerraron», sin pedir datos |
| Dio de baja su número | No se le inscribe y el gate no le contesta |

Una inscripción a medias vive en `inscripcion_chat` (V10) y caduca a las 24 h.

## Por qué no es spam

- **Solo contesta.** Nunca escribe primero: responde a quien le escribió con el enlace, en texto
  libre y dentro de la ventana de 24 h que abrió esa persona.
- El gate deja pasar el origen `INSCRIPCION` a un número que aún no es asistente, **solo con
  texto** (nunca plantillas). Siguen valiendo la BAJA, el tope de respuestas (30/día) y la ventana.
- El QR sale como respuesta (`a_pedido`), no gasta el tope de envíos del evento.
- Nada proactivo: quien se inscribe en el chat no recibe la plantilla de confirmación (ya leyó
  «¡Listo!» ahí). La landing sí la manda, porque ahí nadie abrió conversación.

## Dónde verlo

- **Consola → Conversaciones**: cada mensaje, entrante y saliente, con su estado (enviado,
  entregado, leído, fallido, rechazado por el gate). «Solo las que necesitan respuesta» deja las
  conversaciones con la ventana abierta donde la persona escribió y nada le llegó después
  (etiqueta *Responder*), o donde el bot le dijo «le pasamos tu mensaje al equipo» y nadie siguió
  (*Pasado al equipo*). Un mensaje rechazado o fallido no cuenta como respuesta.
- **Logs**: `inscripcion_chat.inicio`, `inscripcion_chat.inscrita`, `inscripcion_chat.rechazada`.
