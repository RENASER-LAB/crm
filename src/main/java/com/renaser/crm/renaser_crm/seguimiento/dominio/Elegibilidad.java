package com.renaser.crm.renaser_crm.seguimiento.dominio;

import java.time.Duration;
import java.time.Instant;

/**
 * Quién se califica y se lista (spec 031, FR-004 y D-09). Reglas puras.
 *
 * <p>Solo entra quien <b>ya recibió el mensaje único</b> de la spec 026 hace más de 3 días y no se inscribió (o se
 * inscribió pero su pago sigue pendiente). Una persona con BAJA, «no me escriban» o supresión global nunca entra
 * (principio II): ni se califica ni se lista, y esa exclusión gana sobre cualquier otra señal.
 */
public final class Elegibilidad {

    /** D-09: el mensaje único tiene que haber salido hace más de 3 días. */
    public static final Duration ESPERA = Duration.ofDays(3);

    public enum Motivo {
        ELEGIBLE,
        /** BAJA o supresión global: nunca se califica ni se lista. */
        SIN_CONSENTIMIENTO,
        /** Nunca recibió el mensaje único (sigue esperando, lo descartó o lo retiró). */
        SIN_MENSAJE_UNICO,
        /** El mensaje único salió hace 3 días o menos. */
        MUY_RECIENTE,
        /** Ya se inscribió y no debe plata. */
        INSCRITO;

        public boolean elegible() {
            return this == ELEGIBLE;
        }
    }

    private Elegibilidad() {
    }

    /**
     * @param estado          el del interesado de la landing (OFRECIDO o INSCRITO son los que pueden seguir)
     * @param mensajeEnviadoEn cuándo salió el mensaje único; {@code null} si no salió
     * @param bajaOSupresion  BAJA del asistente o supresión global del teléfono
     * @param pagoPendiente   se inscribió y su orden de pago sigue sin pagarse
     */
    public static Motivo evaluar(String estado, Instant mensajeEnviadoEn, boolean bajaOSupresion, boolean pagoPendiente,
                                 Instant ahora) {
        if (bajaOSupresion || "SUPRIMIDO".equals(estado)) {
            return Motivo.SIN_CONSENTIMIENTO;
        }
        boolean inscrito = "INSCRITO".equals(estado);
        if (inscrito && !pagoPendiente) {
            return Motivo.INSCRITO;
        }
        if (!inscrito && !"OFRECIDO".equals(estado)) {
            return Motivo.SIN_MENSAJE_UNICO;
        }
        if (mensajeEnviadoEn == null) {
            return Motivo.SIN_MENSAJE_UNICO;
        }
        if (mensajeEnviadoEn.isAfter(ahora.minus(ESPERA))) {
            return Motivo.MUY_RECIENTE;
        }
        return Motivo.ELEGIBLE;
    }
}
