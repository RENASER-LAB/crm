package com.renaser.crm.renaser_crm.agentes.dominio;

/** Cómo se accede al evento: decide si el reporte habla de ingresos. {@code GRATIS} nunca los menciona. */
public enum Acceso {
    PAGO,
    GRATIS,
    MIXTO;

    public boolean hablaDeIngresos() {
        return this != GRATIS;
    }
}
