package com.renaser.crm.renaser_crm.shared.ports;

/**
 * La persona respondió (spec 044, G5, A-03): la lección siguiente sale ya. Lo implementa {@code scheduling} (dueño de la agenda); lo usa
 * {@code conversationclient} cuando el bot avisa. Repetirlo no libera nada de más: la respuesta se anota una sola vez.
 */
public interface RespuestaALeccion {

    /** @return cuántas lecciones liberó para salir ahora */
    int alResponder(String telefonoE164);
}
