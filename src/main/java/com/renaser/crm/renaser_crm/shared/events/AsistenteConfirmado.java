package com.renaser.crm.renaser_crm.shared.events;

import java.util.List;
import java.util.UUID;

/**
 * Publica P2 {@code attendee} · escucha P1 {@code scheduling}: programa recordatorios,
 * ubicación y encuesta para cada día aplicable.
 */
public record AsistenteConfirmado(UUID asistenteId, List<UUID> diaEventoIds) {
}
