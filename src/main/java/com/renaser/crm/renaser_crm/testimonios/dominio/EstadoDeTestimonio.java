package com.renaser.crm.renaser_crm.testimonios.dominio;

/** El ciclo de un testimonio (spec 044, G8): del resumen al permiso y al video; {@code REVOCADO} es final. */
public enum EstadoDeTestimonio {
    RESUMEN, CON_PERMISO, CON_ARCHIVO, PUBLICABLE, REVOCADO
}
