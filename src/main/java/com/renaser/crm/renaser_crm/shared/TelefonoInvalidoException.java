package com.renaser.crm.renaser_crm.shared;

/** El teléfono no se pudo llevar a E.164. La API lo traduce a {@code 400}. */
public class TelefonoInvalidoException extends RuntimeException {

    public TelefonoInvalidoException(String mensaje) {
        super(mensaje);
    }
}
