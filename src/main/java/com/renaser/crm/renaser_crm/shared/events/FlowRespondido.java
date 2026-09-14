package com.renaser.crm.renaser_crm.shared.events;

import java.util.Map;
import java.util.UUID;

/**
 * Publica P1 · escucha P2 {@code attendee}.
 *
 * <p>{@code flowId} es el nombre del Flow ({@code seleccion_dias} | {@code feedback_evento}).
 * {@code datos} es el {@code nfm_reply} ya normalizado.
 */
public record FlowRespondido(UUID asistenteId, String flowId, Map<String, Object> datos) {
}
