package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * ¿Esta persona está en una lista de espera? ({@code cupos} lo implementa.) Quien espera un cupo todavía no tiene
 * entrada, aunque el evento sea gratuito (specs/023): {@code attendee} lo consulta sin conocer cómo se guardan los cupos.
 */
public interface ListaDeEspera {

    boolean enEspera(UUID asistenteId);
}
