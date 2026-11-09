# intake — P2

`POST /api/intake`, la entrada desde la landing.

- Normaliza el teléfono a E.164 (`shared/TelefonoNormalizador`).
- **Asistente + consentimiento en una sola transacción**: si el consentimiento no se guarda,
  no hay asistente.
- Idempotente por `(telefono_normalizado, evento_id)`: `201` si es nuevo, `200` si ya existía.
- `422 {code}`: `SIN_CONSENTIMIENTO` · `SUPRIMIDO` (teléfono en `supresion_global` o asistente en
  `BAJA`) · `REGISTRO_CERRADO` (pasó `cierre_registro_min` antes del inicio de todos los días
  pedidos). Cada rechazo queda auditado.
- Publica `AsistenteRegistrado`.
- `SembradorDev` (perfil `dev`): evento demo desde el vault + 3 asistentes, idempotente.
- `ConsentimientoWhatsApp`: el texto y la versión del consentimiento que el feed publica al bot de
  conversación (`conversationclient.PublicacionesConversacion`).
- La inscripción por WhatsApp la conversa el bot de `conversation-service` y llega por
  `conversationclient.OperacionesConversacion` a `IntakeService`. La inscripción por chat del bot
  de Spring (`InscripcionPorWhatsApp`, `RecordatorioInscripcion`, tabla `inscripcion_chat`) se quitó:
  ver `docs/limpieza-bot-antiguo.md`. La tabla queda con su historia; `KpisLector` la sigue leyendo.
- `web/`: `IntakeController` (`POST /api/intake`) con `IntakeRequest`, `IntakeResponse` y `TicketEmitidoDto` (spec 027: antes en `api/`).
