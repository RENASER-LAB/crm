package com.renaser.crm.renaser_crm.shared.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Acción <b>propuesta</b> por el agente. P1 nunca la ejecuta: la entrega a
 * {@link com.renaser.crm.renaser_crm.shared.ports.AgentActionSink}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Accion(TipoAccion tipo, String diaEventoId, List<String> dias) {

    public static Accion de(TipoAccion tipo) {
        return new Accion(tipo, null, null);
    }
}
