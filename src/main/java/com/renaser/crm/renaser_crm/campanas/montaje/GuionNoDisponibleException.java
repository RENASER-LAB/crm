package com.renaser.crm.renaser_crm.campanas.montaje;

/**
 * El jar se construyó sin {@code registro.js}. Un HTML final sin guion no registraría a nadie, así
 * que en modo final se para aquí (503) en vez de entregar un archivo que parece bueno y no lo es.
 */
public class GuionNoDisponibleException extends RuntimeException {

    public GuionNoDisponibleException(String mensaje) {
        super(mensaje);
    }
}
