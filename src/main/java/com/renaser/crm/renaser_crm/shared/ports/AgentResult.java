package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;

/**
 * Salida de {@code POST /agent/invoke}. {@code intencion} es lista cerrada, sin "otros"
 * (§2.2 del plan de integración).
 */
public record AgentResult(String intencion, String respuesta, List<AccionAgente> acciones,
                          boolean handoff, double confianza) {

    public AgentResult {
        acciones = acciones == null ? List.of() : List.copyOf(acciones);
    }
}
