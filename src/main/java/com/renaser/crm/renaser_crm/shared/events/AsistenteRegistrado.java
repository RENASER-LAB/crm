package com.renaser.crm.renaser_crm.shared.events;

import java.util.List;
import java.util.UUID;

/** Publica P2 {@code intake} · escucha P1 {@code scheduling}: programa la confirmación inmediata. */
public record AsistenteRegistrado(UUID asistenteId, UUID eventoId, List<UUID> diaEventoIds) {
}
