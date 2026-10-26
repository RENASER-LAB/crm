package com.renaser.crm.renaser_crm.attendee;

import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;

/** Se pidió una entrada para alguien cuya inscripción es de pago y todavía no pagó. La API responde {@code 409}. */
public class EntradaSinPagoException extends OperacionNoPermitidaException {

    public static final String RAZON = "pago_pendiente";

    public EntradaSinPagoException(UUID asistenteId) {
        super("La entrada se activa cuando se confirma el pago de esta inscripción (" + asistenteId + ").");
    }
}
