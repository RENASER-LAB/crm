package com.renaser.crm.renaser_crm.shared.events;

import java.util.List;
import java.util.UUID;

/**
 * Publica P1 · Escucha P2 {@code attendee}. Acción {@code ELEGIR_DIAS} del agente.
 *
 * <p>Los ids son una <b>propuesta</b>: P2 descarta los que no sean días del evento de esa persona.
 */
public record AsistenteEligioDias(UUID asistenteId, List<UUID> diaEventoIds) {

    public AsistenteEligioDias {
        diaEventoIds = diaEventoIds == null ? List.of() : List.copyOf(diaEventoIds);
    }
}
