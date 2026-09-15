package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Salida de {@link PolicyGate#evaluar(SolicitudEnvio)}.
 * {@code AUTORIZADO | RECHAZADO(motivo) | SUPRIMIDO(motivo) | DIFERIDO}.
 *
 * <p>Solo {@link #autorizado()} habilita un envío. Cualquier otro valor obliga al consumidor a no
 * enviar; el motivo ya quedó auditado por el gate.
 */
public record Decision(Resultado resultado, MotivoDecision motivo, String detalle) {

    public enum Resultado {
        AUTORIZADO,
        RECHAZADO,
        SUPRIMIDO,
        DIFERIDO
    }

    private static final Decision AUTORIZADO = new Decision(Resultado.AUTORIZADO, null, null);

    public static Decision autorizado() {
        return AUTORIZADO;
    }

    public static Decision rechazado(MotivoDecision motivo, String detalle) {
        return new Decision(Resultado.RECHAZADO, motivo, detalle);
    }

    public static Decision suprimido(MotivoDecision motivo, String detalle) {
        return new Decision(Resultado.SUPRIMIDO, motivo, detalle);
    }

    public static Decision diferido(MotivoDecision motivo, String detalle) {
        return new Decision(Resultado.DIFERIDO, motivo, detalle);
    }

    public boolean esAutorizado() {
        return resultado == Resultado.AUTORIZADO;
    }
}
