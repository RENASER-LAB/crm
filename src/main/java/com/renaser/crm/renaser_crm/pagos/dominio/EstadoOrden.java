package com.renaser.crm.renaser_crm.pagos.dominio;

import java.util.EnumSet;
import java.util.Set;

/**
 * Estado de una orden de pago. Las transiciones son un dato, no una cadena de {@code if}.
 *
 * <p>{@code VENCIDA → PAGADA} existe a propósito: si la persona pagó después del plazo, el dinero ya entró y se
 * respeta (queda anotado como tardío).
 */
public enum EstadoOrden {

    PENDIENTE,
    PAGADA,
    VENCIDA,
    ANULADA,
    REEMBOLSADA;

    public Set<EstadoOrden> siguientes() {
        return switch (this) {
            case PENDIENTE -> EnumSet.of(PAGADA, VENCIDA, ANULADA);
            case VENCIDA -> EnumSet.of(PAGADA);
            case PAGADA -> EnumSet.of(REEMBOLSADA);
            case ANULADA, REEMBOLSADA -> EnumSet.noneOf(EstadoOrden.class);
        };
    }

    public boolean puedeIrA(EstadoOrden destino) {
        return siguientes().contains(destino);
    }
}
