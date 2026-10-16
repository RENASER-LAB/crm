package com.renaser.crm.renaser_crm.redes.automatizacion;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code renaser.redes.automatizacion.*} (specs/014). Todo secreto llega por variable de entorno; vacío no
 * impide arrancar: la consola dice qué falta.
 *
 * @param modo            {@code fake} (dev y pruebas: sin Meta real) o {@code meta}
 * @param claveCifrado    32 bytes en base64 con que el CRM guarda las credenciales de las cuentas
 * @param claveTransito   32 bytes en base64 ({@code REDES_CLAVE_TRANSITO}) con que viajan al portero
 * @param servicioToken   credencial que el portero presenta al CRM (catálogo y sobre)
 * @param porteroUrl      origen interno del portero (salud y simulador); vacío = sin portero
 * @param porteroToken    credencial del CRM ante el portero
 * @param appIdInstagram  app de Meta de Instagram (OAuth)
 * @param appIdFacebook   app de Meta de Facebook/Messenger (OAuth)
 * @param appSecretInstagram secreto de la app de Instagram
 * @param appSecretFacebook  secreto de la app de Facebook
 * @param redirectUri     dirección pública de vuelta de OAuth
 * @param consolaUrl      dónde se devuelve a la persona tras conectar
 * @param graphVersion    versión de la Graph API
 * @param limiteInicialPct arranca al 80 % del tope de Meta
 */
@ConfigurationProperties(prefix = "renaser.redes.automatizacion")
public record AutomatizacionProperties(String modo, String claveCifrado, String claveTransito, String servicioToken,
                                       String porteroUrl, String porteroToken, String appIdInstagram,
                                       String appIdFacebook, String appSecretInstagram, String appSecretFacebook,
                                       String redirectUri, String consolaUrl, String graphVersion,
                                       Integer limiteInicialPct) {

    public AutomatizacionProperties {
        if (modo == null || modo.isBlank()) modo = "fake";
        if (graphVersion == null || graphVersion.isBlank()) graphVersion = "v26.0";
        if (limiteInicialPct == null || limiteInicialPct < 1 || limiteInicialPct > 100) limiteInicialPct = 80;
        if (consolaUrl == null) consolaUrl = "";
    }

    public boolean falso() {
        return !"meta".equals(modo);
    }

    public static boolean hay(String valor) {
        return valor != null && !valor.isBlank();
    }
}
