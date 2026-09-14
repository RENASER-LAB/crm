package com.renaser.crm.renaser_crm.intake;

import com.renaser.crm.renaser_crm.shared.dto.CodigoError;

/** Rechazo de negocio del intake. La API lo traduce a {@code 422 {code, message}}. */
public class IntakeRechazadoException extends RuntimeException {

    private final CodigoError codigo;

    public IntakeRechazadoException(CodigoError codigo, String mensaje) {
        super(mensaje);
        this.codigo = codigo;
    }

    public CodigoError getCodigo() {
        return codigo;
    }
}
