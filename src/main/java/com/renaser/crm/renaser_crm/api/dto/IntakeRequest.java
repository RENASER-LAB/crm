package com.renaser.crm.renaser_crm.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

/** {@code IntakeRequest} de {@code contracts/openapi-crm.yaml}. */
public record IntakeRequest(
        @NotBlank String eventoSlug,
        @NotBlank String nombre,
        @NotBlank String telefono,
        @Email String email,
        List<LocalDate> dias,
        @NotNull @Valid Consentimiento consentimiento,
        Origen origen) {

    public record Consentimiento(
            @NotNull Boolean aceptado,
            @NotBlank String textoVersion,
            @NotBlank String textoAceptado,
            String ip,
            @NotNull CanalOrigen canalOrigen) {
    }

    public record Origen(@JsonProperty("utm_source") String utmSource,
                         @JsonProperty("ctwa_clid") String ctwaClid) {
    }
}
