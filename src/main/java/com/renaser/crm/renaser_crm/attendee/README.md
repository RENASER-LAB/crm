# attendee — P2

El asistente, el evento, sus días y **la máquina de estados**.

- Entidades: `Evento`, `DiaEvento`, `Asistente`, `InscripcionDia`, `Feedback` (`V3__p2_feedback.sql`).
- `AsistenteService` es el **único** sitio donde cambia `asistente.estado`
  (`Asistente.aplicarEstado` es de paquete). Toda transición aplicada escribe en `auditoria` y
  publica `AsistenteEstadoCambiado`; toda transición rechazada también se audita, con el motivo.
  `BAJA` es terminal.
- `EventosDeP1Listener`: `AsistenteConfirmo`, `AsistenteCancelo`, `FlowRespondido`
  (`seleccion_dias` / `feedback_evento`) y `EstadoEntregaActualizado`. Nada se aplica sin validar
  contra el estado actual — eso cubre las `acciones[]` que el agente propone.
- `VaultEventConfigSource`: implementación real de `EventConfigSource` leyendo
  `vault/eventos/<slug>.md`, con caché invalidada por `lastModified`.
- `ContactoLookup`: lectura (solo lectura) de tablas de P1 para resolver
  `providerMessageId` → asistente.
- `RespuestasDelBot`: implementa `RespuestasBotSource` (menú de bienvenida y respuestas
  configurables del bot, V11) y las operaciones de la pantalla `/bot` (`/api/admin/bot`). Las
  reglas de forma (límites de WhatsApp) están en `ReglasDelBot`.
- `Interesados`: implementa `InteresadosSink` (V12). Quién escribió o preguntó y no se inscribió,
  con temperatura FRIO < TIBIO < CALIENTE que solo sube. Se convierte al escuchar
  `AsistenteRegistrado`; se borra con `AsistenteSolicitoBaja` o con un «NO» al consentimiento.
  La consola lo lee en `/api/admin/interesados`.
