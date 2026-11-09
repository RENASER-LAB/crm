package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/**
 * Publica {@code attendee} al eliminar un evento limpio (spec 030), dentro de su misma transacción · Escucha
 * {@code conversationclient}, que retira del bot lo que ya tenía publicado de ese evento (después de borrarlo el
 * feed ya no podría saber que existió).
 */
public record EventoEliminado(UUID eventoId) {
}
