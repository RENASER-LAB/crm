package com.renaser.crm.renaser_crm.agentes.dominio;

import java.util.Optional;

/**
 * Los tipos de propuesta permitidos (spec 032, D-02). Un conjunto cerrado: no hay tipos de precio ni de cupos.
 */
public enum TipoDePropuesta {
    /** Anunciar desde la cuenta que mejor convierte (aunque sea de otra marca) o mover el anuncio a los días con más registros. */
    CUENTA_O_DIA("Cuenta o día del anuncio"),
    /** Cambiar el texto del anuncio o de la landing, o una variante A/B nueva. */
    MENSAJE_O_LANDING("Mensaje o landing"),
    /** Enlaza con la bandeja de Seguimiento (spec 031). */
    RECUPERAR_INTERESADOS("Recuperar interesados");

    private final String texto;

    TipoDePropuesta(String texto) {
        this.texto = texto;
    }

    public String texto() {
        return texto;
    }

    public static Optional<TipoDePropuesta> de(String nombre) {
        if (nombre == null) {
            return Optional.empty();
        }
        for (TipoDePropuesta t : values()) {
            if (t.name().equals(nombre.strip())) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }
}
