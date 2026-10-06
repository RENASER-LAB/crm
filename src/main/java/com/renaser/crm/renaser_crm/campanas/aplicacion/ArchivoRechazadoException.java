package com.renaser.crm.renaser_crm.campanas.aplicacion;

/** El archivo subido no se acepta: 413 si es grande, 415 si no es del tipo que se espera (HTML o imagen). */
public class ArchivoRechazadoException extends RuntimeException {

    private final boolean demasiadoGrande;

    public ArchivoRechazadoException(String mensaje, boolean demasiadoGrande) {
        super(mensaje);
        this.demasiadoGrande = demasiadoGrande;
    }

    public boolean demasiadoGrande() {
        return demasiadoGrande;
    }
}
