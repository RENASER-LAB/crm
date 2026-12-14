package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/** Los tres periodos de la pantalla (S-02): 12 meses, 90 días o 30 días. */
public enum Dias {
    ANIO(365), TRIMESTRE(90), MES(30);

    private final int valor;

    Dias(int valor) {
        this.valor = valor;
    }

    public int valor() {
        return valor;
    }

    public static Dias de(int valor) {
        for (Dias d : values()) {
            if (d.valor == valor) return d;
        }
        throw new IllegalArgumentException("El periodo debe ser 365, 90 o 30 días.");
    }
}
