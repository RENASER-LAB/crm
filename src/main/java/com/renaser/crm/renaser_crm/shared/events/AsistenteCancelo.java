package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/** Publica P1 · escucha P2 {@code attendee}. Disparado por el botón {@code NO_PODRE}. */
public record AsistenteCancelo(UUID asistenteId) {
}
