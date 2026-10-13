package com.renaser.crm.renaser_crm.conversationclient;

/** Errores del contrato; nunca contienen credenciales ni datos de otra ficha. */
public class ErrorIntegracion extends RuntimeException {
    public final int status;
    public final String code;

    public ErrorIntegracion(int status, String code) {
        super(code);
        this.status = status;
        this.code = code;
    }
}
