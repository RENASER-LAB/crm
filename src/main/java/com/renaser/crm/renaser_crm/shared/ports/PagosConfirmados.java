package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * ¿Esta persona tiene un pago confirmado? ({@code pagos} lo implementa). Es el único dato de pagos que
 * necesita {@code attendee} para decidir si alguien puede tener entrada, sin conocer Hotmart ni ninguna
 * pasarela (specs/018, R0).
 */
public interface PagosConfirmados {

    boolean tienePagoConfirmado(UUID asistenteId);
}
