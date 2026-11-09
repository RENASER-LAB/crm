package com.renaser.crm.renaser_crm.interesados.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.renaser.crm.renaser_crm.interesados.dominio.Etapa;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** El cuerpo de {@code PUT /api/interesados} ({@code InteresadoRequest} de {@code contracts/openapi-crm.yaml}). */
public record InteresadoRequest(
        @NotBlank String eventoSlug,
        @NotBlank @Size(max = 120) String nombre,
        @NotBlank String telefono,
        @NotNull Etapa etapa,
        LocalDate dia,
        @Valid Consentimiento consentimiento,
        Origen origen,
        @Size(max = 64) String clave) {

    /** Se valida en el caso de uso: sin casilla es un 422 {@code consentimiento_requerido}, no un 400. */
    public record Consentimiento(Boolean aceptado, String textoVersion, String textoAceptado) {
    }

    public record Origen(@JsonProperty("utm_source") String utmSource,
                         @JsonProperty("utm_campaign") String utmCampaign,
                         @JsonProperty("utm_content") String utmContent,
                         @JsonProperty("ctwa_clid") String ctwaClid,
                         @JsonProperty("campana") String campana) {
    }
}
