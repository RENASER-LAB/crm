package com.renaser.crm.renaser_crm.shared.events;

/** Publica P1 · escucha P2 {@code attendee}. */
public record EstadoEntregaActualizado(String providerMessageId, EstadoEntrega estado) {
}
