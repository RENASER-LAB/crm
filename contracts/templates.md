# Plantillas de WhatsApp — nombres exactos y orden de variables

Registra P1. Usan P1 `scheduling/` y P2 `api/`. **Si cambia un nombre aquí, cambia en todos lados.**

| Nombre | Variables (orden) | Categoría | Extra |
|---|---|---|---|
| `confirmacion_registro` | `{{1}}` nombre · `{{2}}` evento · `{{3}}` fecha | Utility | botones `CONFIRMO` / `NO_PODRE` |
| `recordatorio_evento` | `{{1}}` nombre · `{{2}}` evento · `{{3}}` tiempoRestante · `{{4}}` sede | Utility | reutilizable −2 h / −1 h |
| `ubicacion_evento` | `{{1}}` nombre · `{{2}}` evento | Utility | seguido de `sendLocation` |
| `qr_acceso` | `{{1}}` nombre · `{{2}}` evento | Utility | header IMAGE (PNG del QR) |
| `entrada_dia` | `{{1}}` nombre · `{{2}}` evento · `{{3}}` día y hora («Jueves 30 de octubre, 6:00 p. m.») | Utility | header IMAGE (PNG del QR) · botones `CONFIRMO_DIA:<día>` / `NO_PODRE_DIA:<día>` (specs/021) |
| `encuesta_post_evento` | `{{1}}` nombre · `{{2}}` evento | Utility | botón abre Flow `feedback_evento` |
| `prueba_disponible_postulante` | `{{1}}` nombre de pila · `{{2}}` vacante | Utility | avisos `PRUEBA_DISPONIBLE` y, hasta que Meta apruebe `prueba_mas_tiempo_postulante`, `PRUEBA_MAS_TIEMPO` de EX fuera de la ventana; finalidad `POSTULACION` (spec 007) |
| `avance_postulacion` | `{{1}}` nombre de pila · `{{2}}` vacante | Utility | aviso `POSTULACION_AVANZA` de EX fuera de la ventana; finalidad `POSTULACION` (spec 007) |
| `avisos_activados` | `{{1}}` nombre de pila | Utility | confirmación de `POST /v1/ex/vinculaciones` con `ACTIVACION` (encendió los avisos de WhatsApp en el portal de EX) fuera de la ventana; dentro sale como texto con las mismas palabras. Como mucho una cada 24 h; sin aprobar, se omite con `plantilla_no_aprobada`. Finalidad `POSTULACION` (spec 034) |
| `continuar_postulacion` | `{{1}}` nombre de pila · `{{2}}` vacante · `{{3}}` plataforma («una plataforma de empleo» si no se conoce) · botón URL «Completar postulación» con `{{1}}` = `vacanteId` | Utility | el WhatsApp único a quien fue invitado por correo desde Drive y a las 24 h no postuló (`POST /v1/ex/recordatorios`, V97 de EX); siempre como plantilla. Finalidad `POSTULACION`: la sincronización la crea como `TRAMITE` y hay que cambiarla una vez (`meta/plantillas/README.md`); sin eso, `503 finalidad_plantilla_invalida` (reintentable) |

Todas incluyen: `Responde BAJA para dejar de recibir estos mensajes.`

## Flows (estáticos, sin endpoint)

| Flow | Campos | Llega como |
|---|---|---|
| `seleccion_dias` | checkbox por `dia_evento` | `FlowRespondido.datos.dias[]` (ids) |
| `feedback_evento` | `calificacion` 1–5 · `bien` texto · `mejorar` texto | `FlowRespondido.datos.{calificacion, bien, mejorar}` |

## Ids de botón que P1 parsea
`CONFIRMO` → `AsistenteConfirmo` · `NO_PODRE` → `AsistenteCancelo`

### `entrada_dia` (specs/021): la entrada de cada día con «¿vienes?»

Sale en lugar de `entrada_evento` en cuanto Meta la aprueba (`ChannelPolicy.estadoDe("entrada_dia")`), solo la que se
programa sola a −`qr_min` del inicio de ese día (la víspera) y solo cuando el bot envía el número (fase NUEVO). Mientras no
esté aprobada, sale `entrada_evento` como hasta ahora, sin botones.

Texto propuesto (`meta/plantillas/entrada_dia.json`, categoría Utility, idioma `es`):

```
[cabecera: imagen del QR]
Hola {{1}}, aquí tienes tu entrada para {{2}}.
Te esperamos el {{3}}. Muéstrala en la puerta y no la compartas.
¿Vienes?
Responde BAJA para dejar de recibir estos mensajes.
[Confirmo] [No podré]
```

Los botones se mandan con **payload explícito** (`button.payload` al enviar, componente `button` / `quick_reply`), que es
lo que vuelve en el webhook y lleva el día: `CONFIRMO_DIA:<dia_evento_id>` y `NO_PODRE_DIA:<dia_evento_id>`. El texto visible
(«Confirmo», «No podré») no se usa para decidir.

| Payload | Efecto |
|---|---|
| `CONFIRMO_DIA:<día>` | operación `CONFIRMAR_DIA`: marca solo ese día (`inscripcion_dia.confirmado_en`) y su recordatorio lejano se suprime |
| `NO_PODRE_DIA:<día>` | `ELEGIR_DIAS` con los demás días (o `CANCELAR_PARTICIPACION` si era el único): se quita el día, se cancelan sus pendientes y la entrada |
Texto libre que dispara `AsistenteSolicitoBaja`: `baja`, `stop`, `no me escribas`, `dar de baja` (insensible a mayúsculas y puntuación).

## Plantillas de las citas uno a uno (spec 040, C7)

Los **nombres no están en el código**: cada agenda guarda el nombre de la plantilla Meta de cada aviso (categoría `UTILITY`, finalidad `TRAMITE`, origen `AGENDA`). Las variables son fijas. Se crean y aprueban después; una agenda no se activa mientras falte alguna.

| Aviso (clave en la agenda) | Cuándo sale | Variables | Botón |
|---|---|---|---|
| `confirmacion` | al agendar desde el panel; por chat sale como texto libre de la agenda | `{{1}}` nombre (o «hola») · `{{2}}` fecha y hora local · `{{3}}` responsable · `{{4}}` enlace (o «te lo enviamos antes») | «Reagendar» (`CITA_REAGENDAR:<cita>`) |
| `recordatorioLargo` | 24 h antes (editable por agenda) | las mismas cuatro | «Reagendar» |
| `recordatorioCorto` | 1 h antes (editable por agenda) | las mismas cuatro | «Reagendar» |
| `preparacion` | tras confirmar, o N minutos antes | `{{1}}` nombre · `{{2}}` texto de preparación (una línea, ≤ 1000) | — |
| `reagendar` | al marcar «No asistió» o al cancelar con aviso | `{{1}}` nombre · `{{2}}` fecha de la cita | «Reagendar» |

Los parámetros se arman **al enviar**: cambiar el enlace de la agenda llega a los avisos que aún no salieron.

## Publicador asistido de grupos (spec 044, G2)

Tres plantillas internas, `UTILITY`, para avisar a la administradora (y al jefe) fuera de la ventana de 24 h. Cada una lleva un botón de respuesta rápida «Ver mensaje» cuyo payload pone el bot al enviar: `gpub:ver:<id de la publicación>`; al tocarlo, el bot entrega el mensaje listo con el botón «Publicado» (`gpub:ok:<id>`). **No se envían a Meta sin el OK de Ricardo.**

| Plantilla | A quién y cuándo | Variables | Botón |
|---|---|---|---|
| `grupo_publicar_aviso` | administradora, a la hora de la publicación (nivel 1) | `{{1}}` nombre · `{{2}}` grupo | «Ver mensaje» (`gpub:ver:<id>`) |
| `grupo_publicar_recordatorio` | administradora y segundo administrador, a los 30 min sin marcar (nivel 2) | `{{1}}` nombre · `{{2}}` grupo | «Ver mensaje» (`gpub:ver:<id>`) |
| `grupo_publicar_sin_marcar` | responsable `JEFE`, a los 60 min sin marcar (nivel 3) | `{{1}}` nombre · `{{2}}` grupo · `{{3}}` administradora · `{{4}}` hora | «Ver mensaje» (`gpub:ver:<id>`) |
