package com.renaser.crm.renaser_crm.intake.web;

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
        Origen origen,
        Boolean requierePago,
        String prueba) {

    /**
     * La forma de antes de la inscripción de prueba. {@code prueba} es opcional (constitución VI): la marca del enlace
     * «Abrir la página para probar» del paso 6 de una landing (specs/033). Con una marca vigente, el registro no crea
     * a nadie ni manda nada.
     */
    public IntakeRequest(String eventoSlug, String nombre, String telefono, String email, List<LocalDate> dias,
                         Consentimiento consentimiento, Origen origen, Boolean requierePago) {
        this(eventoSlug, nombre, telefono, email, dias, consentimiento, origen, requierePago, null);
    }

    /**
     * La forma de antes del pago con Hotmart. {@code requierePago} es opcional (constitución VI): en
     * {@code true}, el evento se paga aparte y la entrada sale cuando Hotmart avisa el pago aprobado
     * (specs/009-pagos-hotmart), no al registrarse.
     */
    public IntakeRequest(String eventoSlug, String nombre, String telefono, String email, List<LocalDate> dias,
                         Consentimiento consentimiento, Origen origen) {
        this(eventoSlug, nombre, telefono, email, dias, consentimiento, origen, null, null);
    }

    public record Consentimiento(
            @NotNull Boolean aceptado,
            @NotBlank String textoVersion,
            @NotBlank String textoAceptado,
            String ip,
            @NotNull CanalOrigen canalOrigen) {
    }

    /**
     * De dónde vino el registro. Todo opcional: las landings de antes solo mandan {@code utm_source}
     * (constitución VI: el contrato solo se amplía con campos opcionales).
     *
     * @param campana        código de la variante (o de la campaña) que escribe el HTML final;
     *                       uno desconocido se ignora y el registro entra igual
     * @param campanaVersion número de versión del HTML final
     */
    public record Origen(@JsonProperty("utm_source") String utmSource,
                         @JsonProperty("ctwa_clid") String ctwaClid,
                         @JsonProperty("utm_campaign") String utmCampaign,
                         @JsonProperty("utm_content") String utmContent,
                         @JsonProperty("campana") String campana,
                         @JsonProperty("campana_version") Integer campanaVersion) {

        /** La forma de antes de las campañas. */
        public Origen(String utmSource, String ctwaClid) {
            this(utmSource, ctwaClid, null, null, null, null);
        }
    }
}
