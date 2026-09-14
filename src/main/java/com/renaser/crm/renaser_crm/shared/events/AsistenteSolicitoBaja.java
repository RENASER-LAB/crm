package com.renaser.crm.renaser_crm.shared.events;

/**
 * Publica P1 · escucha P2 {@code consent}.
 *
 * <p>Va por <b>teléfono</b>, no por asistente: la supresión sobrevive a un registro nuevo.
 */
public record AsistenteSolicitoBaja(String telefono) {
}
