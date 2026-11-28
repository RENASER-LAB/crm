package com.renaser.crm.renaser_crm.shared;

/** 409 con su {@code code} estable ({@code revision_obsoleta}, {@code clave_reutilizada}…) y, si lo hay, lo vigente en {@code actual}. */
public class ConflictoConActualException extends RuntimeException {

    private final String codigo;
    private final transient Object actual;

    public ConflictoConActualException(String codigo, String mensaje, Object actual) {
        super(mensaje);
        this.codigo = codigo;
        this.actual = actual;
    }

    public String codigo() {
        return codigo;
    }

    public Object actual() {
        return actual;
    }
}
