package com.renaser.crm.renaser_crm.whatsapp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.Positive;

/**
 * Ritmo del worker del inbox. Comparte el prefijo {@code renaser.agenda} con
 * {@code scheduling}, pero cada módulo enlaza sólo lo suyo: así ninguno depende de la
 * configuración interna del otro.
 */
@ConfigurationProperties(prefix = "renaser.agenda")
public record InboxProperties(

        /** Más rápido que el de envíos: es la latencia percibida al responder un WhatsApp. */
        @Positive long inboxIntervaloMs,

        @Positive long reaperIntervaloMs,

        /** Minutos tras los que un reclamo se considera abandonado. */
        @Positive int reclamoCaducaMin,

        @Positive int loteInbox) {
}
