package com.renaser.crm.renaser_crm.conversationclient;

/** Errores del contrato; nunca contienen credenciales ni datos de otra ficha. */
public class ErrorIntegracion extends RuntimeException {
    public final int status;
    public final String code;

    /** Datos más para quien consume, por ejemplo {@code cita} (la que ya tiene la persona); nulo casi siempre. */
    public final java.util.Map<String, Object> detalle;

    public ErrorIntegracion(int status, String code) {
        this(status, code, null);
    }

    public ErrorIntegracion(int status, String code, java.util.Map<String, Object> detalle) {
        super(code);
        this.status = status;
        this.code = code;
        this.detalle = detalle;
    }
}
