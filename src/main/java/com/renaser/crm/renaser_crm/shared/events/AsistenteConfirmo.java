package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/**
 * Publica P1 · Escucha P2 {@code attendee}.
 * Botón {@code CONFIRMO} o acción {@code CONFIRMAR_ASISTENCIA} del agente.
 *
 * @param diaEventoId opcional: si viene, confirma solo ese día.
 */
public record AsistenteConfirmo(UUID asistenteId, UUID diaEventoId) {
}
