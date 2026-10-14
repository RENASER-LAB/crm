package com.renaser.crm.renaser_crm.agentclient.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * Configuración del cliente del Agent Service.
 *
 * <p>{@code timeoutMs} solo fija el tiempo de conexión ({@link #connectTimeoutMs()}): un quinto, con
 * tope de 1 s. La lectura la pone cada uso ({@code consola-timeout-ms}, {@code mensaje-libre-timeout-ms}).
 * Antes era el presupuesto total de 5 s de {@code /agent/invoke}, que usaba el bot de Spring.
 */
@ConfigurationProperties(prefix = "renaser.agente")
public record AgenteProperties(

        /** {@code fake} o {@code http}. */
        @NotBlank String modo,

        @NotBlank String baseUrl,

        @Positive int timeoutMs) {

    private static final int CONEXION_MAX_MS = 1000;

    public int connectTimeoutMs() {
        return Math.min(CONEXION_MAX_MS, Math.max(1, timeoutMs / 5));
    }

    /** {@code ruta} sin barra inicial: {@code "agent/conversacion/resumen"}. */
    public String url(String ruta) {
        return baseUrl.endsWith("/") ? baseUrl + ruta : baseUrl + "/" + ruta;
    }

    public boolean esFake() {
        return "fake".equalsIgnoreCase(modo);
    }
}
