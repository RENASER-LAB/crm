# Plantillas de WhatsApp — nombres exactos y orden de variables

Registra P1. Usan P1 `scheduling/` y P2 `api/`. **Si cambia un nombre aquí, cambia en todos lados.**

| Nombre | Variables (orden) | Categoría | Extra |
|---|---|---|---|
| `confirmacion_registro` | `{{1}}` nombre · `{{2}}` evento · `{{3}}` fecha | Utility | botones `CONFIRMO` / `NO_PODRE` |
| `recordatorio_evento` | `{{1}}` nombre · `{{2}}` evento · `{{3}}` tiempoRestante · `{{4}}` sede | Utility | reutilizable −2 h / −1 h |
| `ubicacion_evento` | `{{1}}` nombre · `{{2}}` evento | Utility | seguido de `sendLocation` |
| `qr_acceso` | `{{1}}` nombre · `{{2}}` evento | Utility | header IMAGE (PNG del QR) |
| `encuesta_post_evento` | `{{1}}` nombre · `{{2}}` evento | Utility | botón abre Flow `feedback_evento` |
| `prueba_disponible_postulante` | `{{1}}` nombre de pila · `{{2}}` vacante | Utility | aviso `PRUEBA_DISPONIBLE` de EX fuera de la ventana; finalidad `POSTULACION` (spec 007) |
| `avance_postulacion` | `{{1}}` nombre de pila · `{{2}}` vacante | Utility | aviso `POSTULACION_AVANZA` de EX fuera de la ventana; finalidad `POSTULACION` (spec 007) |

Todas incluyen: `Responde BAJA para dejar de recibir estos mensajes.`

## Flows (estáticos, sin endpoint)

| Flow | Campos | Llega como |
|---|---|---|
| `seleccion_dias` | checkbox por `dia_evento` | `FlowRespondido.datos.dias[]` (ids) |
| `feedback_evento` | `calificacion` 1–5 · `bien` texto · `mejorar` texto | `FlowRespondido.datos.{calificacion, bien, mejorar}` |

## Ids de botón que P1 parsea
`CONFIRMO` → `AsistenteConfirmo` · `NO_PODRE` → `AsistenteCancelo`
Texto libre que dispara `AsistenteSolicitoBaja`: `baja`, `stop`, `no me escribas`, `dar de baja` (insensible a mayúsculas y puntuación).
