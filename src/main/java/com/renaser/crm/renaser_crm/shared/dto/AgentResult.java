package com.renaser.crm.renaser_crm.shared.dto;

import java.util.List;

/**
 * Espejo de {@code AgentResult} en {@code contracts/openapi-agent.yaml}.
 * Obligatorios: {@code intencion, respuesta, acciones, handoff, confianza}.
 *
 * <p>{@code respuesta} va vacía si {@code handoff}.
 */
public record AgentResult(
        Intencion intencion,
        String respuesta,
        List<Accion> acciones,
        boolean handoff,
        double confianza) {

    /** Un resultado sólo es utilizable si cumple el contrato; si no, se usa el fallback. */
    public boolean cumpleContrato() {
        return intencion != null
                && respuesta != null
                && acciones != null
                && confianza >= 0.0d
                && confianza <= 1.0d;
    }

    /** Hay respuesta enviable sólo si no pide handoff y trae texto. */
    public boolean tieneRespuestaEnviable() {
        return !handoff && respuesta != null && !respuesta.isBlank();
    }
}
