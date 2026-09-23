package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/**
 * Publica P1 · Escucha P2 {@code ticketing}. Acción {@code REENVIAR_QR} del agente.
 *
 * @param diaEventoId opcional: si viene, solo ese día; si no, todos sus tickets vigentes.
 */
public record AsistentePidioReenvioQr(UUID asistenteId, UUID diaEventoId) {
}
