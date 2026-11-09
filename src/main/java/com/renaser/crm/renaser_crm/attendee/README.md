# attendee — P2

El asistente, el evento, sus días y **la máquina de estados**.

- Entidades: `Evento`, `DiaEvento`, `Asistente`, `InscripcionDia`, `Feedback` (`V3__p2_feedback.sql`).
- `AsistenteService` es el **único** sitio donde cambia `asistente.estado`
  (`Asistente.aplicarEstado` es de paquete). Toda transición aplicada escribe en `auditoria` y
  publica `AsistenteEstadoCambiado`; toda transición rechazada también se audita, con el motivo.
  `BAJA` es terminal.
- `EventosDeP1Listener`: `AsistenteConfirmo`, `AsistenteCancelo`, `FlowRespondido`
  (`seleccion_dias` / `feedback_evento`) y `EstadoEntregaActualizado`. Nada se aplica sin validar
  contra el estado actual.
- `VaultEventConfigSource`: implementación real de `EventConfigSource` leyendo
  `vault/eventos/<slug>.md`, con caché invalidada por `lastModified`.
- `ContactoLookup`: lectura (solo lectura) de tablas de P1 para resolver
  `providerMessageId` → asistente.
- `RecorridosDelBot`: implementa `RecorridoBot` sobre `bot_recorrido`; hoy lo escribe la atribución
  `(c:…)` del bot de conversación y lo leen el embudo de campañas y los KPIs.
- El menú, las respuestas configurables y el interruptor del bot de Spring (`RespuestasDelBot`,
  `EstadoDelBot`, pantalla `/bot`) se quitaron con él: las tablas `bot_menu`, `bot_respuesta` y
  `bot_estado` quedan con sus datos (`docs/limpieza-bot-antiguo.md`).
- `Interesados`: implementa `InteresadosSink` (V12). Quién escribió o preguntó y no se inscribió,
  con temperatura FRIO < TIBIO < CALIENTE que solo sube. Se convierte al escuchar
  `AsistenteRegistrado`; se borra con `AsistenteSolicitoBaja` o al descartarlo (`InteresadosSink.descartar`).
  La consola lo lee en `/api/admin/interesados`.
- `web/` (spec 027, antes en `api/`): `KpisController`, `KpisService` y `KpisLector` (`GET /api/admin/kpis`) con `KpisResponse`.
  Pendiente de mover: `InteresadosAdminController` y `EventosAdminController` (dependen de `WhatsAppLector` y de la bandeja, que aún están en `api/`).
