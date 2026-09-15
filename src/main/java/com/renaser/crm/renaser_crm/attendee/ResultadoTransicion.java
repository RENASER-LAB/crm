package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.dto.Estado;

/**
 * Qué pasó al intentar mover el estado. Nunca lanza: un rechazo es un dato, queda auditado y el
 * llamador decide.
 *
 * @param rechazo null si se aplicó; el porqué si no
 */
public record ResultadoTransicion(boolean aplicada, Estado desde, Estado hacia, String rechazo) {

    public static ResultadoTransicion aplicada(Estado desde, Estado hacia) {
        return new ResultadoTransicion(true, desde, hacia, null);
    }

    public static ResultadoTransicion rechazada(Estado desde, Estado hacia, String rechazo) {
        return new ResultadoTransicion(false, desde, hacia, rechazo);
    }
}
