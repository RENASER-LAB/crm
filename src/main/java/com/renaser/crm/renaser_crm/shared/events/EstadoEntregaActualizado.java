package com.renaser.crm.renaser_crm.shared.events;

/**
 * Publica P1 · Escucha P2 {@code attendee} (actualiza {@code asistente.ultimo_contacto}).
 *
 * @param estado {@code ENVIADO | ENTREGADO | LEIDO | FALLIDO}
 */
public record EstadoEntregaActualizado(String providerMessageId, String estado) {
}
