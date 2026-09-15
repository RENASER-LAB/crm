package com.renaser.crm.renaser_crm.scheduling.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.validation.constraints.Positive;

/**
 * Reglas de la agenda que no pertenecen al evento.
 *
ci * <p>La zona horaria NO esta aqui: es {@code renaser.zona-horaria}, compartida con P2, y se
 * inyecta como bean {@code ZoneId}. Una sola fuente para todo el sistema.
 */
@ConfigurationProperties(prefix = "renaser.scheduling")
public record SchedulingProperties(

        /** Minutos que se difiere un envío cuando el tier no alcanza o falta un dato de P2. */
        @Positive int diferirMin,

        /**
         * Veces que se reintenta un envío al que le falta un dato que sólo puede dar P2
         * (contexto del asistente, configuración del evento, PNG del ticket).
         *
         * <p>Desde aquí no se distingue «esa persona no existe» de «el servicio de P2 está
         * caído ahora mismo». Dar por perdido un {@code qr_acceso} por lo segundo es alguien
         * que se queda en la puerta, así que se reintenta un número acotado de veces antes de
         * declararlo fallido. Nunca infinito.
         */
        @Positive int maxIntentosDatos,

        Supresion supresion) {

    /**
     * Reglas de supresión al despertar el envío. Están en configuración, y no escondidas en
     * Java, porque una de ellas es discutible y el equipo tiene que poder verla y cambiarla.
     */
    public record Supresion(

            /**
             * Regla del contrato ({@code docs/P1-canal-y-agenda.md}): si al despertar el estado
             * es {@code CONFIRMADO}, el recordatorio más lejano (el primero de
             * {@code recordatorios_min}, el «−2 h») se suprime.
             *
             * <p>Es semánticamente rara —lo normal sería recordar precisamente a quien
             * confirmó— pero es lo que dice el contrato y no se «corrige» por intuición.
             */
            boolean recordatorioLejanoSiConfirmado,

            /**
             * PROPUESTA P1, no está en el contrato: no mandar {@code encuesta_post_evento} a
             * quien quedó {@code NO_SHOW}. Sin esto, alguien que no fue recibe una encuesta
             * sobre un evento al que no asistió.
             *
             * <p>Se deja visible y desactivable porque toca la frontera con P2.
             */
            boolean encuestaSiNoShow) {
    }
}
