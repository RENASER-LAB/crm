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
- `InscripcionPorWhatsApp`: la inscripción conversando (V10). Anota a la persona como interesada
  (`InteresadosSink`): TIBIO al empezar, CALIENTE al dar su nombre.
- `RecordatorioInscripcion`: un «¿seguimos?» a quien se quedó a medias, una sola vez
  (`inscripcion_chat.recordado_en`, V12), tras `renaser.inscripcion-chat.recordatorio-tras` (2 h)
  sin escribir y solo si a su ventana de 24 h le queda `recordatorio-margen` (1 h). Sale por
  `whatsapp.MensajeriaSaliente` con origen `INSCRIPCION`: el gate aplica baja, tope y ventana.
