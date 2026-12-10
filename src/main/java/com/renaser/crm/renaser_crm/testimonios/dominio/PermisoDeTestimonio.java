package com.renaser.crm.renaser_crm.testimonios.dominio;

/** El permiso que dio la persona (spec 044, G7). Lo reconoce el bot con una tabla de frases; la IA nunca lo otorga. */
public enum PermisoDeTestimonio {
    CON_NOMBRE, ANONIMO, SIN_PERMISO;

    /** Con permiso se puede mostrar; sin él, no. */
    public boolean otorga() {
        return this != SIN_PERMISO;
    }
}
