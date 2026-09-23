package com.renaser.crm.renaser_crm.shared;

/** La operación es válida en sí, pero el estado actual no la permite. La API la traduce a {@code 409}. */
public class OperacionNoPermitidaException extends RuntimeException {

    public OperacionNoPermitidaException(String mensaje) {
        super(mensaje);
    }
}
