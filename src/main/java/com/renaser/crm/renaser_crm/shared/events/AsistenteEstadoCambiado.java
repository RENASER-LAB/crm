package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/**
 * Publica P2 {@code attendee} · escucha P1 {@code scheduling}.
 *
 * <p>Si {@code a} es {@code CANCELADO} o {@code BAJA}, P1 pasa a {@code CANCELADO} todos los
 * {@code envio_programado} {@code PENDIENTE} de esa persona. Los ya enviados no se tocan.
 */
public record AsistenteEstadoCambiado(UUID asistenteId, EstadoAsistente de, EstadoAsistente a) {
}
