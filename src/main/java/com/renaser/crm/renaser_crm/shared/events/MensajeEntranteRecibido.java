package com.renaser.crm.renaser_crm.shared.events;

import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import java.util.Map;
import java.util.UUID;

/** Publica P1 {@code whatsapp} · Escucha P1 {@code agentclient}. P2 no lo usa. */
public record MensajeEntranteRecibido(UUID conversacionId, String telefono, UUID asistenteId,
                                      TipoMensaje tipo, String texto, String botonId,
                                      Map<String, Object> flowDatos, String providerMessageId) {

    public MensajeEntranteRecibido {
        flowDatos = flowDatos == null ? Map.of() : Map.copyOf(flowDatos);
    }
}
