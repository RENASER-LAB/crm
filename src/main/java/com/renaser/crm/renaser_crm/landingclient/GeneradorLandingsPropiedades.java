package com.renaser.crm.renaser_crm.landingclient;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * El generador de landings ({@code renaser.landings.*}).
 *
 * @param modo      {@code http} (producción), {@code fake} (el de mentira) o {@code apagado}. Sin decir nada,
 *                  {@code fake} en los perfiles {@code dev} y {@code test} y {@code apagado} en el resto: así
 *                  producción nunca sube una landing de mentira por olvido
 * @param url       el panel del generador por la red interna (p. ej. {@code http://landings:8444})
 * @param usuario   si el panel pide clave (Basic), su usuario; vacío = sin clave
 * @param clave     y su clave
 * @param timeoutMs cuánto se espera cada respuesta del panel; 10 000 por defecto
 * @param esperaMs  cada cuánto se pregunta por el avance; 5 000 por defecto
 */
@ConfigurationProperties(prefix = "renaser.landings")
public record GeneradorLandingsPropiedades(String modo, String url, String usuario, String clave, Integer timeoutMs,
                                           Integer esperaMs) {

    public GeneradorLandingsPropiedades {
        modo = modo == null || modo.isBlank() ? null : modo.strip().toLowerCase(java.util.Locale.ROOT);
        url = url == null || url.isBlank() ? null : url.strip().replaceAll("/+$", "");
        timeoutMs = timeoutMs == null || timeoutMs <= 0 ? 10_000 : timeoutMs;
        esperaMs = esperaMs == null || esperaMs < 0 ? 5_000 : esperaMs;
    }
}
