package com.renaser.crm.renaser_crm.redes.analisis.dominio;

/** De dónde sale una cuenta. TikTok no entra: no da alcance ni tiempo visto (spec 050, queda fuera). */
public enum Red {
    INSTAGRAM, FACEBOOK;

    /** El nombre del alcance: en Instagram «alcance» y en Facebook «espectadores», y nunca se suman (FR-015). */
    public static Red de(String texto) {
        try {
            return valueOf(texto.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("La red debe ser INSTAGRAM o FACEBOOK.");
        }
    }
}
