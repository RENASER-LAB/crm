package com.renaser.crm.renaser_crm.shared.events;

import java.util.UUID;

/**
 * Publica P2 {@code ticketing} · escucha P1 {@code scheduling}: programa {@code qr_acceso}
 * a {@code -qr_min} del inicio de ese día.
 *
 * <p>El PNG del QR <b>no viaja en el evento</b>: P1 lo pide por {@code TicketAssetSource}
 * en el momento del envío, para no guardar imágenes en la agenda.
 */
public record TicketEmitido(UUID asistenteId, UUID diaEventoId, UUID ticketId) {
}
