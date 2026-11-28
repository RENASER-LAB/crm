package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.UUID;

/**
 * Marcar a mano la etapa «Cita» de una persona en un evento (spec 040, FR-27). Lo implementa {@code contactos} con
 * {@code EtapasManuales.marcar}; lo consume {@code citas} sin importar sus tripas.
 */
public interface EtapaDeOportunidad {

    /**
     * Marca {@code CITA}, salvo que la persona ya sea {@code CLIENTE} en ese evento o que alguien la haya puesto {@code PERDIDO} a mano después
     * de {@code citaPrevia} (la cita anterior de esa persona; nulo si no tenía).
     *
     * @return si la etapa quedó marcada
     */
    boolean marcarCita(String telefono, UUID eventoId, String autor, Instant citaPrevia);
}
