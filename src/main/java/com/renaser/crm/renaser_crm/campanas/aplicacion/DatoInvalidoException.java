package com.renaser.crm.renaser_crm.campanas.aplicacion;

/**
 * La petición se entiende pero no cuadra con el evento (422): un día que no es de este evento, una
 * opción del mapeo que no está en el HTML vigente. Distinto de un 400: el JSON está bien formado.
 */
public class DatoInvalidoException extends RuntimeException {

    public DatoInvalidoException(String mensaje) {
        super(mensaje);
    }
}
