package com.renaser.crm.renaser_crm.shared;

import java.util.Map;

/**
 * Eliminar un evento que ya tiene datos de personas o de dinero (spec 030). La API la traduce a
 * {@code 409 {code: "evento_con_datos", message, detalle}} con los conteos, para que la consola explique el motivo y
 * ofrezca archivarlo.
 */
public class EventoConDatosException extends RuntimeException {

    private final transient Map<String, Long> detalle;

    public EventoConDatosException(String mensaje, Map<String, Long> detalle) {
        super(mensaje);
        this.detalle = detalle;
    }

    public Map<String, Long> getDetalle() {
        return detalle;
    }
}
