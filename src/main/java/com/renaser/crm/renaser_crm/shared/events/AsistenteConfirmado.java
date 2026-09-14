package com.renaser.crm.renaser_crm.shared.events;

import java.util.List;
import java.util.UUID;

/** Publica P2 {@code attendee} · Escucha P1 {@code scheduling} (recordatorios, ubicación, QR). */
public record AsistenteConfirmado(UUID asistenteId, List<UUID> diaEventoIds) {

    public AsistenteConfirmado {
        diaEventoIds = diaEventoIds == null ? List.of() : List.copyOf(diaEventoIds);
    }
}
