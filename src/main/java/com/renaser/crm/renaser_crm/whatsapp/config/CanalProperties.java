package com.renaser.crm.renaser_crm.whatsapp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Reglas del canal en un solo sitio. Las 24 h de la ventana de servicio y las 72 h de la
 * apertura por CTWA son política de Meta, no una constante escondida en una clase.
 */
@ConfigurationProperties(prefix = "renaser.canal")
public record CanalProperties(

        /** {@code fake} o {@code meta}. Es lo único que cambia entre desarrollo y producción. */
        @NotNull Proveedor proveedor,

        /** Ventana de servicio abierta por un mensaje entrante. */
        @Positive int ventanaServicioHoras,

        /** Apertura gratuita por Click-to-WhatsApp. */
        @Positive int ventanaCtwaHoras,

        /** Tope de destinatarios únicos/24 h del número. Se usa cuando no hay fila en BD. */
        @Positive int tierPorDefecto) {

    public enum Proveedor {
        FAKE,
        META,
        /**
         * Ningun canal. No se registra ni {@code WhatsAppGateway} ni {@code ChannelPolicy}.
         *
         * <p>Es el estado real antes de que el numero de Meta este vivo, y el que deja a
         * {@code PolicyGate} DIFERIR en vez de autorizar a ciegas lo que no pudo comprobar.
         */
        NINGUNO
    }
}
