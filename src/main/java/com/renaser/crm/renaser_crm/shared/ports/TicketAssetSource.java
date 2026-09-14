package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/**
 * <b>PROPUESTA P1 — requiere aprobación de P2. No está en {@code contracts/}.</b>
 *
 * <p>HUECO B del análisis: {@code TicketEmitido} trae {@code ticketId}, pero la plantilla
 * {@code qr_acceso} necesita el PNG en la cabecera IMAGE. P1 no firma ni genera tickets y
 * tiene prohibido leer {@code ticket_checkin}.
 *
 * <p>{@code empty} significa «ticket inexistente o invalidado»: P1 marca el envío como
 * fallido con motivo y <b>no</b> manda una plantilla sin imagen.
 *
 * <p>Implementa P2 {@code ticketing} · consume P1 {@code scheduling}.
 */
public interface TicketAssetSource {

    Optional<MediaAdjunto> pngDeTicket(UUID ticketId);
}
