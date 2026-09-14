package com.renaser.crm.renaser_crm.shared;

/** Entidad inexistente. La API lo traduce a {@code 404}. */
public class RecursoNoEncontradoException extends RuntimeException {

    public RecursoNoEncontradoException(String mensaje) {
        super(mensaje);
    }
}
