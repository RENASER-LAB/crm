package com.renaser.crm.renaser_crm.shared.events;

import java.util.List;
import java.util.UUID;

/** Publica P2 {@code intake} · Escucha P1 {@code scheduling} (programa la confirmación). */
public record AsistenteRegistrado(UUID asistenteId, UUID eventoId, List<UUID> diaEventoIds,
                                  boolean enElChat) {

    public AsistenteRegistrado {
        diaEventoIds = diaEventoIds == null ? List.of() : List.copyOf(diaEventoIds);
    }

    /**
     * {@code enElChat}: se inscribió conversando con el bot y ya leyó ahí su «¡Listo!». Mandarle
     * además la plantilla de confirmación sería un mensaje nuestro de más.
     */
    public AsistenteRegistrado(UUID asistenteId, UUID eventoId, List<UUID> diaEventoIds) {
        this(asistenteId, eventoId, diaEventoIds, false);
    }
}
