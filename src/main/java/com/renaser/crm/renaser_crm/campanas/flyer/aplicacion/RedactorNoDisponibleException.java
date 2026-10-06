package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

/**
 * 503: la IA no escribió el texto (agente caído, tiempo agotado, o un texto que no cumplió los
 * límites). La consola lo avisa y ofrece escribir a mano (FR-016). Lleva el motivo
 * ({@code NoDisponible} del contrato).
 */
public class RedactorNoDisponibleException extends RuntimeException {

    private final String motivo;

    public RedactorNoDisponibleException(String motivo) {
        super("La IA no está disponible ahora: " + motivo);
        this.motivo = motivo;
    }

    public String motivo() {
        return motivo;
    }
}
