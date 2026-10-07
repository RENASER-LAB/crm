package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

/** 503: el servicio de imágenes está apagado, sin clave o no respondió (FR-022). El resto del flyer sigue. */
public class FondoNoDisponibleException extends RuntimeException {

    private final String motivo;

    public FondoNoDisponibleException(String motivo) {
        super("El fondo con IA no está disponible ahora: " + motivo);
        this.motivo = motivo;
    }

    public String motivo() {
        return motivo;
    }
}
