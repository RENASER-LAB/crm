package com.renaser.crm.renaser_crm.grupos.dominio;

/** Lo que el bot informa de una publicación (spec 044, G2). Los nombres son los del contrato de integración. */
public enum AvanceDePublicacion {
    ENTREGADA, RECORDADA, AVISADA_JEFE, PUBLICADA, FALLIDA;

    public static AvanceDePublicacion de(String nombre) {
        try {
            return valueOf(nombre == null ? "" : nombre.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Estado desconocido: " + nombre);
        }
    }
}
