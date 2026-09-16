package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * Toda la configuración de Meta en un solo sitio.
 *
 * <p>La versión de Graph API vive aquí y <b>sólo aquí</b>: hardcodearla en varias clases es
 * lo que convierte una actualización de Meta en una cacería.
 *
 * <p>Ningún valor tiene default con secreto. Se rellenan por variables de entorno
 * ({@code .env.example}); nunca por Git.
 */
@ConfigurationProperties(prefix = "renaser.meta")
public record MetaProperties(
        String appId,

        /** {@code META_APP_SECRET}. Firma de {@code X-Hub-Signature-256}. Nunca se loguea. */
        String appSecret,

        /** {@code WHATSAPP_TOKEN} del system user, sin expiración. Nunca se loguea. */
        String token,

        String phoneNumberId,

        String businessAccountId,

        /** {@code WEBHOOK_VERIFY_TOKEN}. Sólo se compara; nunca se loguea. */
        String verifyToken,

        @NotBlank String graphVersion,

        @NotBlank String baseUrl,

        @Positive int connectTimeoutMs,

        @Positive int readTimeoutMs,

        /** Tope del cuerpo del webhook. Evita que un POST gigante consuma memoria. */
        @Positive int maxPayloadBytes,

        /** Idioma con el que se registraron las plantillas en Meta. */
        @NotBlank String idiomaPlantillas,

        /** Reintentos ante errores transitorios del proveedor. Nunca infinito. */
        @Positive int maxIntentosProveedor,

        /**
         * Cada cuánto se relee el estado de aprobación de las plantillas desde Graph API.
         *
         * <p>No es un capricho: Meta puede pausar o revocar una plantilla ya aprobada por
         * calidad o por reportes, y seguir enviándola es lo que hace que caiga el número.
         */
        @Positive int plantillasRefrescoMs) {

    /** {@code https://graph.facebook.com/v23.0/<phoneNumberId>/messages} */
    public String urlMensajes() {
        return "%s/%s/%s/messages".formatted(baseUrl, graphVersion, phoneNumberId);
    }

    /** {@code https://graph.facebook.com/v23.0/<phoneNumberId>/media} */
    public String urlMedia() {
        return "%s/%s/%s/media".formatted(baseUrl, graphVersion, phoneNumberId);
    }

    /**
     * {@code https://graph.facebook.com/v23.0/<businessAccountId>/message_templates}
     *
     * <p>Cuelga de la WABA y no del número: las plantillas pertenecen a la cuenta de negocio.
     */
    public String urlPlantillas() {
        return "%s/%s/%s/message_templates".formatted(baseUrl, graphVersion, businessAccountId);
    }

    public boolean credencialesCompletas() {
        return noVacio(token) && noVacio(phoneNumberId) && noVacio(appSecret);
    }

    private static boolean noVacio(String valor) {
        return valor != null && !valor.isBlank();
    }
}
