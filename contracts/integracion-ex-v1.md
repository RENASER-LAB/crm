# Integración EX ↔ bot de WhatsApp, v1

Contrato entre EX (la plataforma de selección) y el servicio de conversaciones de RENASER para las
novedades de postulantes por WhatsApp. Es el mismo de `specs/novedades-por-whatsapp.md` en el
repositorio de EX y de `specs/Draft/007-novedades-de-postulantes/spec.md` aquí: si uno cambia, cambian los
dos. Las rutas del bot también están en `openapi-conversation.yaml` (`/v1/ex/*`).

En el bot todo va detrás de `CONVERSATION_EX_MODE` (`disabled` por defecto, `fake` o `real`).
Apagado, las rutas `/v1/ex/*` responden `404` y el bot no llama a EX.

## Reglas comunes

- **`telefono`**: siempre E.164 con `+` (`+51987654321`, patrón `^\+[1-9][0-9]{7,14}$`). Para
  compararlo con el `wa_id` de Meta (sin `+`) el bot le quita el `+`.
- **`postulacionRef`**: referencia opaca de EX, de 1 a 64 caracteres. El bot no le da sentido.
- **Límites**:

  | Campo | Máximo |
  |---|---|
  | `nombre` | 60 caracteres, una línea |
  | `vacante` | 60 caracteres, una línea |
  | `titulo` | 80 caracteres, una línea |
  | `novedades[].texto` | 300 caracteres |
  | `texto` de un aviso o de un error | 1000 caracteres |
  | `novedades` por respuesta | 8 |

  El `texto` de `/vinculos` puede venir vacío (el primer mensaje fue un adjunto o un Flow).
- **Fechas**: ISO 8601 con zona (`2026-10-13T10:00:00-05:00` o `…Z`).

### Firma

Igual en las dos direcciones y en todas las llamadas:

Las dos cabeceras son obligatorias.

- `X-Renaser-Marca`: la hora en segundos Unix, de 1 a 12 dígitos.
- `X-Renaser-Firma`: HMAC-SHA256, en hexadecimal (64 caracteres, en mayúsculas o minúsculas), de
  `marca + "." + ruta + "." + cuerpo`.
  - `ruta` es el path completo, sin host ni query: `/v1/ex/avisos` en un sentido y
    `/api/v1/integraciones/whatsapp/vinculos` en el otro.
  - `cuerpo` son los bytes exactos que viajan.
- Se compara en tiempo constante y se rechaza una marca a más de 5 minutos de la hora del servidor,
  en el pasado o en el futuro.
- Un secreto por dirección: `CONVERSATION_EX_SECRETO_ENTRADA` firma lo que EX manda al bot y
  `CONVERSATION_EX_SECRETO_SALIDA` lo que el bot manda a EX. En `real`, cada uno tiene al menos 32
  caracteres, no es un valor de desarrollo (`solo-desarrollo-…`) y son distintos entre sí. Con
  `disabled` no se validan.

```python
import hashlib, hmac, time

def firmar(secreto: bytes, ruta: str, cuerpo: bytes) -> dict:
    marca = str(int(time.time()))
    firma = hmac.new(secreto, marca.encode() + b"." + ruta.encode() + b"." + cuerpo, hashlib.sha256)
    return {"X-Renaser-Marca": marca, "X-Renaser-Firma": firma.hexdigest()}
```

### Errores y reintentos

- El bot responde sus errores con su formato de siempre:
  `{code, message, correlation_id, retryable, details}` (`details` es opcional y estas rutas no lo
  envían). Comprueba en este orden y responde el primer error que encuentra:
  1. Integración apagada: `404 ruta_no_disponible`.
  2. Cuerpo de más de 64 KiB (65 536 bytes), firmado o no: `413 cuerpo_excesivo`, definitivo. El
     tamaño se comprueba al leer el cuerpo, antes que la firma.
  3. Sin firma válida (falta una cabecera, tiene otro formato, la marca está fuera de los 5
     minutos o no corresponde a esa ruta y ese cuerpo): `401 firma_invalida`. La firma se comprueba
     antes que el contenido: una petición sin firma válida nunca llega a la validación.
  4. Cuerpo que no cumple el contrato (campos de más, límites, tipos): `400 validacion`.
  5. Sin base disponible, o sin número al que atribuir la llamada (ver abajo): `503`
     reintentable (`persistencia_no_disponible`, `ex_cuenta_no_disponible`). En `/v1/ex/avisos`,
     un `avisoId` repetido con otro contenido: `409 aviso_distinto`. En `/v1/ex/vinculaciones`,
     `409 SUPRIMIDO`, definitivo (el código va en `code`, como los demás).
- Los errores de EX llevan `{codigo, texto}`.
- **Reintentos**, en los dos lados: un `5xx`, un `429`, un `401` (puede ser un cambio de secreto a
  medias), un tiempo agotado o un error de red son reintentables. Cualquier otro `4xx` es definitivo
  y se registra.

## EX llama al bot (`/v1/ex/…`)

| Ruta | Cuerpo | Respuesta |
|---|---|---|
| `POST /v1/ex/esperas` | `{telefono, postulacionRef, caducaEn, consentimiento: {tipo, version, texto, aceptadoEn}}` | `204`. Repetida, renueva la caducidad y el consentimiento. |
| `POST /v1/ex/avisos` | `{avisoId, telefono, postulacionRef, tipo, nombre, vacante, texto}` | `202 {avisoId}`. Repetida igual: `202 {avisoId}`. Repetida distinta: `409 aviso_distinto`. |
| `POST /v1/ex/revocaciones` | `{telefono, postulacionRef, motivo}` | `204`, aunque no hubiera nada que cerrar. |
| `POST /v1/ex/vinculaciones` | `{telefono, nombre, motivo, postulaciones: [{postulacionRef, vacante}], consentimiento: {texto, version, aceptadoEn}}` | `200 {postulaciones: [{postulacionRef}], confirmacionEnviada}`. Si no, `409 SUPRIMIDO` (specs 034 y 045). |
| `POST /v1/ex/recordatorios` | `{recordatorioId, telefono, nombre, vacante, vacanteId, plataforma}` | `202 {recordatorioId}`. Repetido igual: `202` sin enviar otra vez. Repetido distinto: `409 RECORDATORIO_DISTINTO`. Si no sale: `409 SUPRIMIDO` (definitivo) o `503 <motivo>` (reintentable). Con la integración apagada, `503` (V97 de EX, ver abajo). |

El bot atribuye estas llamadas al número de WhatsApp principal si está en fase NUEVO (los
números añadidos después, como los de YCloud, no cuentan); sin principal en NUEVO, al único número de
WhatsApp en NUEVO. Si no hay a cuál (ninguno, o varios sin principal), responde
`503 ex_cuenta_no_disponible`, reintentable, y
no guarda nada.

- **Esperas.** Ese número va a escribir para esa postulación antes de `caducaEn` (EX la pone 24 h
  después). Un número puede estar anunciado para varias postulaciones. `consentimiento.tipo` es
  `WHATSAPP`; `version`, la del texto aceptado (por ejemplo `1.0`, hasta 32 caracteres); `texto`, el
  texto exacto que vio (hasta 4000). Las esperas caducadas no cuentan y el bot las borra.
- **Avisos.** `avisoId` es un UUIDv7 y la clave de idempotencia. `tipo`: `PRUEBA_DISPONIBLE`,
  `POSTULACION_AVANZA` o `PRUEBA_MAS_TIEMPO` (otro es `400 validacion`). `PRUEBA_MAS_TIEMPO` lo manda EX
  cuando el equipo le da más tiempo para la prueba del puesto a quien no la completó (EX V89). `nombre`: el nombre de pila. `vacante`: el
  título. `texto`: el mensaje completo para la ventana abierta.
  - El aviso queda **omitido** (no sale nada) si el número está dado de baja, si no hay un vínculo
    activo para ese número y esa postulación, o si ya hubo 5 avisos encolados de esa postulación ese
    día (hora de Lima). Se responde igual `202`.
  - Si sale: como texto con la ventana de 24 h abierta y al menos 1 h de margen; si no, como la
    plantilla de su tipo (`prueba_disponible_postulante` o `avance_postulacion`, con `1` = nombre y
    `2` = vacante). `PRUEBA_MAS_TIEMPO` usa `prueba_disponible_postulante` hasta que Meta apruebe
    `prueba_mas_tiempo_postulante`. Lo despacha la cola de envíos del bot; EX no recibe aviso de entrega.
- **Revocaciones.** `motivo`: `DEJAR_DE_RECIBIR`, `CAMBIO_CELULAR`, `PROCESO_TERMINADO` o
  `BORRADO_DATOS`. Cierra el vínculo de esa postulación, revoca su autorización y borra la espera.
  Con `BORRADO_DATOS`, el vínculo cerrado y los avisos de esa postulación pierden el teléfono.
  Durante 30 días tras un `PROCESO_TERMINADO`, si la persona escribe, el bot contesta «No tienes
  procesos activos…» sin llamar a EX. Apagar los avisos en el portal es una revocación
  `DEJAR_DE_RECIBIR` por cada vínculo: el número no queda dado de baja.
- **Vinculaciones (specs 034 y 045).** Vincula sin mensaje las postulaciones de un número, haya escrito
  o no al bot; EX solo la usa con números comprobados.
  - `motivo`: `ACTIVACION` (la persona encendió los avisos de WhatsApp en el portal) o
    `NUEVA_POSTULACION` (postuló con los avisos ya encendidos). Otro, `400 validacion`, igual que sin
    `postulaciones` (de 1 a 100), con el teléfono mal formado o con el consentimiento sin `texto`.
    `nombre` es el nombre de pila (60, una línea) y `vacante`, el título (60, una línea).
  - Spec 045: si el número nunca escribió al bot, el bot crea su identidad y su conversación con el
    número principal (marcada como iniciada por el bot, de postulante: no es un lead) y sigue igual.
    Ya no responde `404 SIN_CONVERSACION`.
  - `NUEVA_POSTULACION` con el número dado de baja: `409` con `code: "SUPRIMIDO"`, y no vincula.
  - `ACTIVACION` con el número dado de baja: el bot levanta la baja (alta `PORTAL_EX`; la baja se
    conserva en `supresion_alta`). Tras el alta el número vuelve a recibir todo, también eventos y
    campañas.
  - Por cada postulación crea (o deja como está) el vínculo activo y su autorización `POSTULACION`
    (365 días) sobre la conversación del número, con el consentimiento recibido como
    evidencia. Una postulación con el vínculo cerrado por `PROCESO_TERMINADO` o `BORRADO_DATOS` no se
    reabre: se ignora y no sale en la respuesta.
  - Con `ACTIVACION` encola la confirmación `avisos_activados` (`1` = nombre); con la ventana de 24 h
    abierta (y 1 h de margen) sale como texto con las mismas palabras. Como mucho una cada 24 h. Sin la
    plantilla aprobada, la activación se hace igual y la confirmación se omite (`plantilla_no_aprobada`
    en la auditoría). `NUEVA_POSTULACION` no manda nada: el primer aviso llega por `/v1/ex/avisos`,
    salvo a un número que nunca escribió al bot (spec 045): la primera vez que se le vincula se encola
    `avisos_activados`, también con `NUEVA_POSTULACION`.
  - Spec 045: a un número que nunca escribió ningún aviso de `/v1/ex/avisos` le llega antes que
    `avisos_activados`. Si aún no tiene esa confirmación, el aviso la encola primero; si no puede salir
    (plantilla sin aprobar), el aviso queda `OMITIDO` con `sin_confirmacion`. Si la confirmación se
    rechaza al despacharla, el aviso queda `ENCOLADO` pero su envío se rechaza (`sin_confirmacion`), como
    cualquier envío que la política rechaza al despachar; el aviso siguiente vuelve a intentar la
    confirmación primero.
  - `confirmacionEnviada` (spec 045, 09/12/2026): `true` solo si en ESA llamada el bot encoló
    `avisos_activados` (plantilla o texto). `false` si no la mandó: ya hubo una en las últimas 24 h,
    `NUEVA_POSTULACION` de un número que ya hablaba con el bot o que ya tuvo su confirmación, plantilla
    sin aprobar, rechazo de la política o sin postulaciones vinculadas. EX muestra «Te mandamos un
    WhatsApp para confirmarlo» solo con `true` (ausente o `null` cuenta como `false`).
  - Si ninguna postulación se puede vincular y el número no tiene conversación, responde
    `200 {postulaciones: []}` sin crearla.
  - `postulaciones` de la respuesta: las del cuerpo que quedaron con vínculo activo, también las que
    ya lo tenían. Idempotente por teléfono y postulación: repetida responde lo mismo y no duplica nada.
  - Si un número dado de baja escribe al bot con una espera vigente (`/v1/ex/esperas` se acepta aunque
    esté de baja), el mensaje cuenta como alta `PORTAL_EX` en el acto y sigue como un primer mensaje: el
    bot llama a `/vinculos`. Si `/vinculos` responde un error del contrato, el alta queda hecha igual y
    el bot contesta su `texto`.

- **Recordatorios a invitados (V97 de EX).** El contrato es el de EX,
  `docs/CONTRATO-RECORDATORIOS-A-INVITADOS.md`: a quien fue invitado por correo desde Drive y a las
  24 h no postuló, **un** WhatsApp con la plantilla `continuar_postulacion`. EX decide a quién, el
  horario (9:00–20:00 de Lima), el tope (100 al día), los duplicados y las bajas que conoce; el bot no
  repite nada de eso.
  - `recordatorioId`: UUID de EX, la clave de idempotencia. `nombre` (nombre de pila) y `vacante`
    (título): 60 caracteres, una línea. `vacanteId`: entero positivo (en JSON un número, no un texto).
    `plataforma`: `Indeed`, `Bumeran` o «una plataforma de empleo», 60 caracteres, una línea. Sin un
    campo (también sin `telefono`), con uno de más o fuera de su forma: `400 validacion`.
  - Sale como plantilla siempre, también con la ventana de 24 h abierta: `1` = `nombre`, `2` =
    `vacante`, `3` = `plataforma`, y el botón «Completar postulación» con `vacanteId` de sufijo
    (`…/vacantes/{{1}}`, la página pública de la vacante, sin token). Lo despacha la cola de envíos de
    siempre con el origen `POSTULACION`.
  - **La autorización.** La persona no escribió al bot: la base legal, decidida en EX, es que postuló
    por una plataforma de empleo y el mensaje lo dice (aviso de utilidad sobre su propia postulación,
    una sola vez, con BAJA). Cada recordatorio crea su propia autorización `POSTULACION`, válida 24 h y
    solo para ese envío, con evidencia `{texto, version, origen: "EX", tipo: "PLATAFORMA_EMPLEO",
    alcance: "RECORDATORIO", plataforma, recordatorioId, vacanteId, recibidoEn}`. No crea vínculo.
  - **Si la persona contesta**, la atiende una persona del equipo, no el bot: el bot general no sabe de
    la invitación. Al ingresar el mensaje, si es lo primero que la persona escribe después del
    recordatorio, el recordatorio es lo último que el bot le escribió (ya salió, no está pendiente ni
    rechazado) y salió hace menos de 30 días, la conversación pasa a `PENDIENTE_HUMANO` sin respuesta del
    bot, con un pase de motivo `invitacion_ex` («Respondió a la invitación a postular»; el resumen lleva
    el nombre y la vacante del recordatorio) y sus alertas de siempre, que llevan el nombre del
    recordatorio. Una reacción, un sticker o un texto de solo emojis no es una respuesta: no abre el pase,
    no cuenta como «lo primero que escribe» y el bot no lo contesta (a una reacción o un sticker no
    contesta nunca, en ninguna conversación, y tampoco cuentan como «respondió» en los seguimientos, los
    flujos del recorrido, los pedidos con propósito ni el aviso de lección al CRM). Ese pase **no vuelve solo al bot**
    por tiempo (`CONVERSATION_DEVOLVER_AL_BOT_MIN` no lo toca): solo cuando alguien del equipo lo
    devuelve o lo cierra. Si lo **devuelve**, lo que escriba después lo atiende el bot como siempre; si
    lo **cierra**, rige la regla de las conversaciones cerradas (si vuelve a escribir, la conversación
    reabre esperando a quien la cerró, sin bot). No aplica a la BAJA (se procesa igual que siempre) ni a
    quien tiene un vínculo activo o una espera vigente de EX (su flujo de postulante sigue igual).
    Mientras espera a una persona, y también mientras la conversación siga cerrada, otro recordatorio a
    ese número responde `503 atencion_humana` (reintentable), como con cualquier conversación atendida.
  - **Si después postula**, el pase de la invitación se cierra solo y la conversación vuelve al bot
    (`AUTOMATICA`, sin responsable), esté esperando a una persona o cerrada por ese pase: cuando escribe
    con una espera vigente de EX (`/v1/ex/esperas`, «Escribir por WhatsApp» en el portal), el bot de
    postulantes atiende ese mensaje y vincula (lo escrito antes queda como visto); cuando EX lo vincula
    (`/v1/ex/vinculaciones`), la confirmación y los avisos salen en vez de rechazarse con
    `atencion_humana`. Solo si el estado actual viene de ese pase: esperando sin responsable con el pase
    abierto, o cerrada por el mismo cierre que cerró el pase (sin otra toma, devolución o cierre después).
    Si alguien del equipo la tomó (`TOMADA`, o una toma que quedó esperando por un envío en vuelo), o si
    después de devolverla alguien la tomó y la cerró por su cuenta, se respeta y no cambia nada.
    Si nunca contestó (solo recibió el recordatorio), EX lo vincula como a cualquier número que nunca
    escribió (spec 045), sobre la conversación del recordatorio: le llega primero `avisos_activados` y lo
    que conteste después lo atiende su flujo de postulante, no pasa a una persona (el recordatorio ya no
    es lo último que el bot le escribió y tiene un vínculo activo).
  - **La plantilla** tiene que estar en `plantilla_autorizada` aprobada, vigente y con finalidad
    `POSTULACION` (la sincronización con Meta la crea como `TRAMITE`; ver `meta/plantillas/README.md`).
  - `202` solo si el envío quedó en cola. Cada invitación admite un solo WhatsApp y EX da por
    `FALLIDO` para siempre cualquier `4xx` (solo reintenta `5xx`, `429` y `401`), así que el bot separa
    los motivos (`DEFINITIVOS` y `REINTENTABLES` en `dominio/recordatorios_ex.py`):
    - **Definitivos** (dependen de la persona y reintentar no los arregla): `409 SUPRIMIDO`, el número
      escribió BAJA al bot. Se guarda (sin conversación ni autorización) y cada repetición recibe lo
      mismo. Un teléfono que no es E.164, o que falta, es `400 validacion`. Un número que Meta rechaza
      se sabe al despachar y llega a EX como resultado `RECHAZADO` con su código.
    - **Reintentables** (configuración o estado del propio bot): `503` con el motivo en `code` y
      `retryable: true`, **sin guardar nada**: la plantilla sin sincronizar o sin aprobar
      (`plantilla_no_aprobada`), con otra finalidad (`finalidad_plantilla_invalida`) u otras variables
      (`variables_plantilla_invalidas`), el número pausado o desconectado (`numero_no_activo`), el tope
      por hora de la conversación (`tope`), una persona del equipo atendiéndola (`atencion_humana`),
      la integración apagada (`CONVERSATION_EX_MODE=disabled`: `503 ruta_no_disponible`, no el `404` de
      las demás rutas), sin número en NUEVO (`ex_cuenta_no_disponible`) y cualquier otro motivo de la
      política. Ya arreglado, el reintento de EX con el mismo `recordatorioId` sale normalmente, una vez.
  - Una BAJA posterior del número revoca la autorización (si el envío no salió, el despachador lo
    rechaza) y se le cuenta a EX por `/bajas`, como la de un vinculado.

## El bot llama a EX (`/api/v1/integraciones/whatsapp/…`)

`CONVERSATION_EX_BASE_URL` lleva solo el origen HTTPS de EX, sin credenciales, ruta ni parámetros;
el bot añade el prefijo. `real` lo exige; en producción, si se rellena, tiene que ser HTTPS aunque
el modo sea `disabled`. Tiempo máximo por llamada: `CONVERSATION_EX_TIMEOUT_S` (3 s por defecto, 10
como máximo).

| Ruta | Cuerpo | Respuesta |
|---|---|---|
| `POST /vinculos` | `{telefono, wamid, texto, recibidoEn}` | `200 {postulaciones: [{postulacionRef}], nombre, novedades: [{vacante, titulo, texto}]}`. Si no, `404 {codigo: "SIN_ANUNCIO", texto}`, `409 {codigo: "PROCESO_TERMINADO", texto}` o `409 {codigo: "BETA_APAGADA", texto}`. |
| `POST /novedades` | `{telefono}` | `200 {novedades: [{vacante, titulo, texto}]}`, con la lista vacía si no hay procesos activos vinculados. |
| `POST /bajas` | `{telefono}` | `204` (cualquier `2xx`), también si no había nada que desvincular. |
| `POST /anuncios` | `{telefono}` | `200 {esperas: [ … ]}`: los anuncios vigentes del número que EX no pudo empujar, con el cuerpo de `/v1/ex/esperas`; la lista puede ir vacía. |
| `POST /recordatorios/resultado` | `{recordatorioId, resultado, codigo, en}` | `204` (cualquier `2xx`), también si EX no conoce el `recordatorioId`. |

- **Cuándo llama.** Solo por números anunciados o ya vinculados, nunca por los demás. Con una
  espera vigente llama a `/vinculos` con el `wamid`, el texto y la hora del primer mensaje del turno.
  Si no, con un vínculo activo, a `/novedades`.
- **Anuncios que no llegaron.** Si escribe un número sin espera vigente (desconocido o ya vinculado
  a otra postulación), al número que atiende a los postulantes y sin que lo atienda antes un botón,
  una lista o una campaña, el bot pide antes `/anuncios`: EX pudo no empujar la espera (CRM apagado o
  caído) y el vínculo debe ir antes que la respuesta. Lo que devuelva se guarda como espera y se
  vincula en el mismo turno. Sin anuncios (o con un EX sin la ruta, `404`) el número no se vuelve a
  consultar en 5 minutos; con EX caído o una respuesta fuera de contrato, en 1 minuto, y el turno
  sigue como antes.
- **`/vinculos` es idempotente.** `postulaciones` son todas las postulaciones activas vinculadas a
  ese número después de la llamada, también las que ya lo estaban; el bot crea los vínculos que le
  falten. `novedades` son las de todos esos procesos. Repetida, devuelve lo mismo.
- El `texto` de los errores de `/vinculos` es lo que el bot contesta, tal cual. Un `404` o `409` con
  otro `codigo` no es una respuesta del contrato: el bot la trata como error y conserva la espera.
- `novedades[].texto` ya trae las palabras del portal; `titulo` solo se usa en el registro.
- `/novedades` es `POST` para que el teléfono no vaya en la URL ni en los registros de acceso.
- **`/bajas`.** Cuando un número con vínculo (o con una espera) pide la baja («BAJA» o una frase
  que el bot reconoce como baja, como «no me escriban más»), el bot lo suprime como siempre y
  encola un trabajo `baja_ex` que llama a `/bajas` hasta que EX responde `2xx`, con espera
  creciente. Un `4xx` definitivo o un `ex_protocolo_invalido` deja el trabajo para
  revisión: `CONFLICTO` si es `409` e `INTERVENCION` en los demás casos.
- **`/recordatorios/resultado` (V97 de EX).** Cómo terminó en Meta cada recordatorio encolado:
  `ENTREGADO` (acuse `delivered`), `LEIDO` (`read`) o `RECHAZADO` (acuse `failed`, o el envío rechazado
  por Meta o por la política al despacharlo). `codigo` va solo con `RECHAZADO`: el código de error de
  Meta (`131026`…) o el motivo del bot, hasta 100 caracteres. `en`: la hora del acuse (la de ahora si
  no hubo acuse). Solo avanza y cada estado se cuenta una vez; `RECHAZADO` es el último. Lo manda el
  worker: con EX caído (red, `401`, `429`, `5xx`) reintenta con espera creciente; un `4xx` definitivo
  queda anotado (`ultimo_error` y la auditoría `ex:recordatorio_resultado_rechazado`) y no se repite.
  Solo mira los recordatorios de los últimos 7 días.
- **EX caído.** El bot contesta «Ahora no podemos consultar tu proceso…» y conserva la espera. Tras
  `CONVERSATION_CIRCUITO_FALLOS` errores reintentables seguidos deja de llamar durante
  `CONVERSATION_CIRCUITO_ABIERTO_S`.
- Las respuestas de EX se leen tolerando campos nuevos, pero con los límites de arriba: una
  respuesta que los incumple es `ex_protocolo_invalido`, igual que una de más de 64 KiB, una
  redirección (`3xx`, el bot no las sigue) o un `2xx` distinto de `200` en `/vinculos` o
  `/novedades`. No se reintenta.

## Qué contesta el bot

Descriptivo: estos textos no cambian ninguna llamada. Desde la spec 014 (postulantes hacia eventos)
los mensajes llevan formato de WhatsApp (`*negrita*`) y,
salvo los rechazos de EX y los avisos, la lista «Ver opciones» del chat de postulantes (📋 Mi proceso ·
💼 Sobre la vacante · 🧭 Etapas del proceso · 📅 Eventos de RENASER · ❓ Dudas del proceso · 🙋 Hablar con
alguien · 🔕 Dejar de recibir). Nada va al CRM de Java.

- Bienvenida, al vincular: «¡Hola, {nombre}! 👋 Ya estamos conectados.», una tarjeta
  `📌 *{vacante}*` + `{texto}` por novedad, en el orden de EX, «Te avisaremos por aquí cuando te toque
  hacer algo.» y «Elige una opción en «Ver opciones» 👇».
- Novedades: «*Tu proceso en RENASER* 💼», una tarjeta por novedad y «Elige una opción en «Ver
  opciones» 👇». Con el tope de 1024 caracteres entran las que caben y después «Y {n} más: míralas en
  el portal, en «Mis procesos».».
- Sin procesos activos: «No tienes procesos activos con avisos por WhatsApp. Puedes ver todo en el
  portal, en «Mis procesos».», con los tres botones del menú general.
- EX no responde: «Ahora no podemos consultar tu proceso 😕. Inténtalo en unos minutos o revisa el
  portal, en «Mis procesos».», con la lista.
- Los rechazos de `/vinculos` (`SIN_ANUNCIO`, `PROCESO_TERMINADO`, `BETA_APAGADA`) se contestan con su
  `texto`, sin lista; los avisos de `/v1/ex/avisos` salen tal cual dentro de la ventana.

## EX simulado

Con `CONVERSATION_EX_MODE=fake` (desarrollo, pruebas y QA; producción lo rechaza) el cliente
responde desde el propio servicio, sin red:

- `/vinculos`: con una espera vigente, `200` con `nombre` «Postulante de prueba» y, por cada espera
  vigente (y cada vínculo ya activo), su `postulacionRef` y la novedad
  `{vacante: "Vacante de prueba", titulo: "Estamos calificando tus respuestas", texto: "Estamos
  calificando tus respuestas. Suele tardar poco."}`; sin espera, `404 SIN_ANUNCIO`.
- `/novedades`: una novedad como la anterior por cada vínculo activo.
- `/bajas` y `/recordatorios/resultado`: `204`, y quedan en el registro del worker.

Las rutas `/v1/ex/*` funcionan igual que en `real`, firmadas con el secreto de desarrollo
`solo-desarrollo-ex-entrada`, para que una prueba o el QA hagan de EX.
