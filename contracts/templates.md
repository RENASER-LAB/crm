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
