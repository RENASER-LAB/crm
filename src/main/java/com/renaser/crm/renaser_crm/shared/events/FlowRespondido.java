package com.renaser.crm.renaser_crm.shared.events;

import java.util.Map;
import java.util.UUID;

/**
 * Publica P1 · Escucha P2 {@code attendee}.
 *
 * <p>{@code flowId} = {@code seleccion_dias} ({@code datos.dias[]} con ids de día) o
 * {@code feedback_evento} ({@code datos.calificacion|bien|mejorar}).
 */
public record FlowRespondido(UUID asistenteId, String flowId, Map<String, Object> datos) {

    public FlowRespondido {
        datos = datos == null ? Map.of() : Map.copyOf(datos);
    }
}
