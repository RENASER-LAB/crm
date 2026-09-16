package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Lo que devuelve {@code GET /<WABA_ID>/message_templates}.
 *
 * <p>{@code ignoreUnknown = true} como en el resto de DTOs de Meta: la respuesta trae muchos
 * más campos de los que aquí interesan y Meta añade otros sin avisar.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MetaPlantillasRespuesta(List<Plantilla> data, Paging paging) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Plantilla(
            String name,
            String language,
            /** APPROVED · PENDING · REJECTED · IN_APPEAL · DISABLED · PAUSED · … */
            String status,
            String category,
            @JsonProperty("rejected_reason") String rejectedReason,
            List<Componente> components) {
    }

    /** Sólo interesa el BODY, que es donde viven las variables {@code {{1}}…{{n}}}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Componente(String type, String text) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Paging(Cursors cursors, String next) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Cursors(String before, String after) {
    }
}
