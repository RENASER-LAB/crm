package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/**
 * Publica P2 {@code ticketing} · Escucha P1 {@code scheduling} (programa el envío del QR).
 *
 * <p>Uno por cada día inscrito. En una reemisión el ticket anterior ya quedó invalidado.
 */
public record TicketEmitido(UUID asistenteId, UUID diaEventoId, UUID ticketId) {
}
