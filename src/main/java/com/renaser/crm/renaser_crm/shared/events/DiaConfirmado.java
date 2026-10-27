package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/**
 * Publica P2 {@code attendee} · Escucha P1 {@code scheduling}. La persona pulsó «Confirmo» en la entrada de
 * un día (specs/021): ese día pasa a recordársele aunque el resto de su inscripción siga sin confirmar.
 */
public record DiaConfirmado(UUID asistenteId, UUID diaEventoId) {
}
