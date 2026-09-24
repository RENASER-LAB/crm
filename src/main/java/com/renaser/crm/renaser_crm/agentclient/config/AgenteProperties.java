package com.renaser.crm.renaser_crm.agentclient.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * Configuración del puente hacia el Agent Service.
 *
 * <p>{@code timeoutMs} es el presupuesto <b>total</b> que fija
 * {@code contracts/openapi-agent.yaml}: 5 s. Se reparte entre conexión y lectura para que la
 * suma no pueda pasarse, en vez de poner 5 s en cada uno y acabar esperando diez.
 */
@ConfigurationProperties(prefix = "renaser.agente")
public record AgenteProperties(

        /** {@code fake} o {@code http}. */
        @NotBlank String modo,

        @NotBlank String baseUrl,

        @Positive int timeoutMs,

        /** Respuesta determinista cuando el agente no contesta o pide handoff. */
        @NotBlank String textoFallback) {

    private static final int CONEXION_MAX_MS = 1000;

    public int connectTimeoutMs() {
        return Math.min(CONEXION_MAX_MS, Math.max(1, timeoutMs / 5));
    }

    public int readTimeoutMs() {
        return Math.max(1, timeoutMs - connectTimeoutMs());
    }

    public String urlInvoke() {
        return url("agent/invoke");
    }

    /** {@code ruta} sin barra inicial: {@code "agent/bot/redactar"}. */
    public String url(String ruta) {
        return baseUrl.endsWith("/") ? baseUrl + ruta : baseUrl + "/" + ruta;
    }

    public boolean esFake() {
        return "fake".equalsIgnoreCase(modo);
    }
}
