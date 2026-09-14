package com.renaser.crm.renaser_crm.scheduling.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.Positive;

/** Ritmo del worker de {@code envio_programado}. El contrato pide ~30 s. */
@ConfigurationProperties(prefix = "renaser.agenda")
public record EnvioProperties(

        @Positive long envioIntervaloMs,

        @Positive long reaperIntervaloMs,

        @Positive int reclamoCaducaMin,

        @Positive int loteEnvio) {
}
