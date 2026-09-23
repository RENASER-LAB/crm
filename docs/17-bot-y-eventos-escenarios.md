# 17 · El bot de WhatsApp y la gestión de eventos: cómo funciona y qué hace en cada caso

Estado al 23 sep 2026 (`main` = `324e05a`, en producción). Cómo se comporta hoy el bot en
cada escenario, qué falta y en qué orden conviene hacerlo.

## Cómo funciona, en una línea

WhatsApp → Meta → CRM (Spring) → **identifica a la persona y su evento** → agente (DeepSeek
solo **clasifica** la intención) → **plantilla de respuesta** con los datos del evento →
filtro de envíos (consentimiento, baja, ventana 24 h, tope) → WhatsApp.

- **El modelo no redacta.** Elige 1 de 10 intenciones; el texto sale de
  `agent-service/src/event_agent/agents/chatbot/responses.py`. Por eso no puede inventar una
  dirección, una hora o un precio.
- **Los datos del evento salen del CRM en cada mensaje**, sin caché: lo que se guarda en
  `/eventos` (dirección, enlace de Maps, «Lo que el bot sabe») se usa en la siguiente respuesta.
- **Las acciones se ejecutan de verdad** (confirmar, cancelar, días, reenviar entrada), pero las
  valida la máquina de estados del CRM: el agente propone, el CRM decide.

## Quién escribe

| Caso | Qué hace hoy |
|---|---|
| Inscrito en un evento próximo | Responde sobre ese evento. |
| Inscrito en varios eventos | Si responde a un mensaje nuestro (un botón), el del evento de ese mensaje. Si escribe texto suelto, el **evento más próximo que no pasó**. |
| Su evento ya pasó | Dice que pasó, **sin dirección ni horario**, e invita a la próxima sesión. |
| **Número no inscrito** | ❌ **No recibe respuesta.** Queda en `/conversaciones`. |
| Inscrito con otro número | ❌ No lo reconoce. |

## Qué pregunta

| Caso | Qué hace hoy |
|---|---|
| «Hola», «gracias» | Saluda por su primer nombre y dice qué se puede pedir. |
| «¿Dónde es?» | Sede, dirección y enlace de Google Maps + lo cargado en «Cómo llegar». Si solo hay dirección, arma el enlace de búsqueda de Maps. **Sin dirección cargada, solo dice la ciudad.** |
| «¿A qué hora?» | Fecha y hora + lo cargado en «Horario y recomendaciones». |
| Precio, expositores, qué llevar, cualquier otra cosa | «¡Gracias por escribirnos! 🙌 Le pasamos tu mensaje a nuestro equipo…» (queda en `/conversaciones`). |
| Audio, sticker, foto | Se ignora sin responder. |
| Mensaje en inglés o que intenta cambiar las instrucciones del bot | Pasa al equipo. |

## Qué pide hacer

| Caso | Qué hace hoy |
|---|---|
| «Mi QR» / «no encuentro mi entrada» | Reemite su ticket vigente y **la entrada sale al instante**, aunque ya haya recibido otros mensajes ese día (envío «a pedido»). Si está registrado o confirmado y el evento no pasó. |
| «Confirmo» / botón Confirmo | Pasa a CONFIRMADO. |
| «Ya no voy» / botón No podré | Pasa a CANCELADO. |
| «Voy el jueves» | Cambia sus días **dentro del mismo evento**. |
| Cambiarse a otra sesión | ❌ No se puede por WhatsApp. |
| «Baja» (la palabra) | Baja **inmediata y global** (el CRM, sin pasar por el bot). Irreversible. |
| «No me escriban» (con otras palabras) | El bot le indica que responda BAJA. No se da de baja por interpretación del modelo. |

## Mensajes que salen solos (la secuencia)

Por evento, configurable en `/eventos` → Flujo de mensajes: confirmación al registrarse,
recordatorio 1 día antes, entrada con QR 1 día antes, recordatorio y ubicación 2 h antes,
encuesta 2 h después (solo a quien asistió).

- **Tope diario** por persona (4 u 8 según el evento) para lo que iniciamos nosotros. Las
  **respuestas** del bot y lo que la persona **pide** (su entrada) no lo gastan; tienen su propio
  freno de 30/día contra conversaciones desbocadas.
- Fuera de las **24 h** desde el último mensaje de la persona, Meta solo entrega **plantillas
  aprobadas**. Aprobadas: `confirmacion_registro`, `recordatorio_evento`, `ubicacion_evento`,
  `entrada_evento`, `encuesta_post_evento`. En revisión: `recordatorio_confirmacion`,
  `evento_hoy`, `cambio_evento`.

## Consola

- `/login` con la clave del panel. Los **datos** (`/api/…`) siguen tras la clave de Caddy.
- `/eventos`: crear y editar eventos, días, dirección, «Lo que el bot sabe», flujo de mensajes,
  enlace de registro (`/pase?evento=<slug>`) y tablero por estado.
- Un **día con inscritos no se mueve ni se borra** (sus recordatorios y entradas ya dependen de
  esa hora).
- Cada despliegue reinicia la app unos 20 s: un Guardar en ese momento avisa que el CRM se está
  actualizando.

## Pendiente, por prioridad

1. 🔴 **Responder a números no inscritos** con el enlace de registro (hoy, silencio).
2. 🔴 **Aviso de «sin responder»** al equipo: contador en el menú y/o aviso por correo.
3. 🟠 **Preguntas frecuentes por evento** (precio, expositores, qué llevar) que el bot responda.
4. 🟠 **Responder desde `/conversaciones`** dentro de las 24 h.
5. 🟡 Audios/stickers: responder «por ahora solo leo texto».
6. 🟡 **Reprogramar un evento con inscritos** y avisar con `cambio_evento`.
7. 🟡 Usuarios individuales en la consola.

## Dónde mirar cuando algo falla

- `/conversaciones`: cada mensaje, lo que respondió el bot y su estado (enviado, entregado,
  leído, fallido con motivo).
- Logs (por SSM): `docker compose logs --since 30m app agent`. La cadena de un mensaje es
  `inbound.received` → `agent.invoke.ok intencion=…` → `outbound.sent` / `outbound.suppressed
  motivo=…`. El motivo de un `suppressed` dice quién lo frenó (tope, ventana, consentimiento…).
