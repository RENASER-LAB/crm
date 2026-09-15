package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.UUID;

/**
 * Contenido verificado de un token de check-in. Espejo exacto del payload de
 * {@code contracts/ticket-format.md}: {@code {"v":1,"t":…,"a":…,"d":…,"e":…}}.
 *
 * <p><b>Sin nombre ni teléfono.</b> El nombre lo resuelve el servidor al validar.
 *
 * @param v           versión del formato (1)
 * @param ticketId    {@code t} — id de {@code ticket_checkin}
 * @param asistenteId {@code a}
 * @param diaEventoId {@code d}
 * @param exp         {@code e} — fin de ese día de evento
 */
public record TicketClaims(int v, UUID ticketId, UUID asistenteId, UUID diaEventoId, Instant exp) {

    public boolean vencido(Instant ahora) {
        return !exp.isAfter(ahora);
    }
}
