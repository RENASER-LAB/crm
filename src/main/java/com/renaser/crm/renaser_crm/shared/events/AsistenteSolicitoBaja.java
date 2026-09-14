package com.renaser.crm.renaser_crm.shared.events;

/**
 * Publica P1 · Escucha P2 {@code consent}.
 *
 * <p>Va por <b>teléfono</b>, no por id de asistente: la supresión es global y sobrevive a un
 * registro nuevo en cualquier evento.
 */
public record AsistenteSolicitoBaja(String telefono) {
}
