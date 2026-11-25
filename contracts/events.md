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

## Publicación `marca:<id>` y eventos de la spec 040 (material, agenda y clientes)

`facts` de `type = MARCA` suma tres campos **opcionales**: cada uno **solo se escribe si hay algo**, así que una marca sin biblioteca, sin agendas ni
clientes publica exactamente lo de antes y su hash no cambia.

| Campo | Forma | Notas |
|---|---|---|
| `facts.material` | `[{id, tipo, nombre, descripcion, palabras[], mime, bytes}]` | solo piezas **activas**; sin claves de almacén ni enlaces (el enlace se pide a pedido: `GET /api/integraciones/conversacion/v1/material/{id}/enlace`) |
| `facts.agendas` | `[{id, nombre, frases[], activa, cuenta_id, cobro?}]` | solo agendas activas con número; `cobro` solo si la agenda cobra y con el vocabulario del bot: `PAGO_ANTES` (la consola lo llama `PAGAR_ANTES_DE_ELEGIR`) o `PAGO_DESPUES` (`RESERVAR_Y_PAGAR`); sin cobro no se escribe; sin teléfonos |
| `facts.mensaje_cliente` | texto (≤ 600, con `{nombre}`, `{programa}`, `{asistente}`) | solo si la marca lo guardó; sin él el bot usa uno neutro |
| `facts.material_linea` | texto (≤ 200) | solo si la marca lo guardó: la línea antes de enviar material |

| Evento (CRM interno) | Publica | Escucha | Payload |
|---|---|---|---|
| `ClienteCambiado` | `clientes` | `conversationclient` (empuja a `POST /v1/clientes/aplicar` y reconcilia con `/v1/clientes/reconciliar`) | `marcaId, telefono, programa, accion(ALTA\|BAJA), compradoEn?` |
