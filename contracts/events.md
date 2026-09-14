# Eventos de dominio — Spring `ApplicationEvent`, records en `src/main/java/com/renaser/crm/renaser_crm/shared/events/`

Regla: **P1 nunca escribe en tablas de P2; publica evento. P2 nunca envía WhatsApp; publica evento o llama al puerto.**

| Evento | Publica | Escucha | Payload |
|---|---|---|---|
| `MensajeEntranteRecibido` | P1 `whatsapp` | P1 `agentclient` | `conversacionId, telefono, asistenteId?, tipo(TEXTO\|BOTON\|FLOW), texto?, botonId?, flowDatos?, providerMessageId` |
| `AsistenteConfirmo` | P1 | P2 `attendee` | `asistenteId, diaEventoId?` |
| `AsistenteCancelo` | P1 | P2 `attendee` | `asistenteId` |
| `AsistenteSolicitoBaja` | P1 | P2 `consent` | `telefono` |
| `FlowRespondido` | P1 | P2 `attendee` | `asistenteId, flowId, datos` |
| `EstadoEntregaActualizado` | P1 | P2 `attendee` | `providerMessageId, estado` |
| `AsistenteRegistrado` | P2 `intake` | P1 `scheduling` | `asistenteId, eventoId, diaEventoIds[]` |
| `AsistenteConfirmado` | P2 `attendee` | P1 `scheduling` | `asistenteId, diaEventoIds[]` |
| `AsistenteEstadoCambiado` | P2 `attendee` | P1 `scheduling` (cancela si `CANCELADO`/`BAJA`) | `asistenteId, de, a` |
| `TicketEmitido` | P2 `ticketing` | P1 `scheduling` (programa el envío del QR) | `asistenteId, diaEventoId, ticketId` |

Todos los payloads son `record` inmutables. Se publican **después** del commit de la transacción (`@TransactionalEventListener` del lado que escucha).
