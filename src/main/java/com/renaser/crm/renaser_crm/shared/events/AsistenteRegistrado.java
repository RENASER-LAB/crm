package com.renaser.crm.renaser_crm.shared.events;

import java.util.List;
import java.util.UUID;

/** Publica P2 {@code intake} · Escucha P1 {@code scheduling} (programa la confirmación). */
public record AsistenteRegistrado(UUID asistenteId, UUID eventoId, List<UUID> diaEventoIds) {

    public AsistenteRegistrado {
        diaEventoIds = diaEventoIds == null ? List.of() : List.copyOf(diaEventoIds);
    }
}
