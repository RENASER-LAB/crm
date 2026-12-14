package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/** «Flyer» no es un tipo de Meta: toda imagen o carrusel lo es (D-03). */
public enum Formato {
    VIDEO, FLYER;

    public static Formato de(String texto) {
        try {
            return valueOf(texto.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("El formato debe ser VIDEO o FLYER.");
        }
    }
}
