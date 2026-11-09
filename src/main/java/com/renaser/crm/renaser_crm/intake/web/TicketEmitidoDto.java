package com.renaser.crm.renaser_crm.intake.web;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Ticket vigente de un día, tal y como sale en la respuesta del intake.
 *
 * <p>Lo consume la landing para pintar el QR en el momento en que la persona
 * termina de inscribirse, sin tener que esperar al WhatsApp. El {@code token} es
 * el mismo que se envía por el canal: ver {@code contracts/ticket-format.md}.
 */
public record TicketEmitidoDto(UUID diaEventoId, LocalDate fecha, String token) {
}
