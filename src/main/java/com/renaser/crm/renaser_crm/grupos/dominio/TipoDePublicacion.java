package com.renaser.crm.renaser_crm.grupos.dominio;

/** Qué se publica en el grupo (spec 044, G1). Imagen y audio salen de la biblioteca de material; el texto no lleva pieza. */
public enum TipoDePublicacion {
    TEXTO, IMAGEN, AUDIO;

    public boolean llevaPieza() {
        return this != TEXTO;
    }

    /** WhatsApp no admite pie en un audio: el texto de un audio es solo una nota para la administradora. */
    public boolean llevaPie() {
        return this != AUDIO;
    }
}
