package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Respuesta de {@code POST /<phone_number_id>/messages}. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MetaRespuestaEnvio(List<Mensaje> messages) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Mensaje(String id) {
    }

    public String primerMessageId() {
        return messages == null || messages.isEmpty() ? null : messages.get(0).id();
    }
}
