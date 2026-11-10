package com.renaser.crm.renaser_crm.agentes.dominio;

/** Cómo le fue a una propuesta hecha (spec 032, D-03). */
public enum Veredicto {
    FUNCIONO("Funcionó"),
    NO_FUNCIONO("No funcionó"),
    SIN_EVIDENCIA("Sin evidencia");

    private final String texto;

    Veredicto(String texto) {
        this.texto = texto;
    }

    public String texto() {
        return texto;
    }
}
