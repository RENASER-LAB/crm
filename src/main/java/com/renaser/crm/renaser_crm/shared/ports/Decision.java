package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Veredicto de {@link PolicyGate}. Contrato §2.4:
 * {@code AUTORIZADO | RECHAZADO(motivo) | SUPRIMIDO(motivo) | DIFERIDO}.
 */
public record Decision(Resultado resultado, String motivo) {

    public enum Resultado {
        AUTORIZADO,
        RECHAZADO,
        SUPRIMIDO,
        /** El tier no alcanza hoy: se reintenta más tarde, no se descarta. */
        DIFERIDO
    }

    public static Decision autorizado() {
        return new Decision(Resultado.AUTORIZADO, null);
    }

    public static Decision rechazado(String motivo) {
        return new Decision(Resultado.RECHAZADO, motivo);
    }

    public static Decision suprimido(String motivo) {
        return new Decision(Resultado.SUPRIMIDO, motivo);
    }

    public static Decision diferido(String motivo) {
        return new Decision(Resultado.DIFERIDO, motivo);
    }

    public boolean autorizada() {
        return resultado == Resultado.AUTORIZADO;
    }
}
