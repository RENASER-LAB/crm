package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/**
 * Publica P1 · escucha P2 {@code attendee}.
 *
 * <p>P1 <b>no</b> cambia el estado del asistente: solo informa que la persona pulsó
 * {@code CONFIRMO}. La transición la decide P2.
 */
public record AsistenteConfirmo(UUID asistenteId, UUID diaEventoId) {
}
