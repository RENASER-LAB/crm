package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/** Dos decimales: lo mismo que ve la persona y lo mismo que se le manda a la IA, para que el Validador las reconozca. */
public final class Redondeo {

    private Redondeo() {
    }

    public static double dos(double valor) {
        return Math.round(valor * 100.0) / 100.0;
    }

    public static Double dos(Double valor) {
        return valor == null ? null : dos(valor.doubleValue());
    }
}
