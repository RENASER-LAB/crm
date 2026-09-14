package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Respuesta de {@code POST /<phone_number_id>/media}. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MetaRespuestaMedia(String id) {
}
