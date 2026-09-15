package com.renaser.crm.renaser_crm.shared.events;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.util.UUID;

/**
 * Publica P2 {@code attendee} en <b>toda</b> transición · Escucha P1 {@code scheduling}
 * (cancela los pendientes si {@code CANCELADO} o {@code BAJA}).
 */
public record AsistenteEstadoCambiado(UUID asistenteId, Estado de, Estado a) {
}
