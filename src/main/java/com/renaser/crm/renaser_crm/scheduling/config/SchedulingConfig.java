package com.renaser.crm.renaser_crm.scheduling.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Beans de la agenda. */
@Configuration
public class SchedulingConfig {

    /**
     * Reloj único del sistema, en la zona configurada.
     *
     * <p>Es un bean a propósito: la regla de envío tardío y los offsets se prueban moviendo el
     * reloj, no esperando dos horas. Y fija la zona en un solo punto — el vault no declara
     * timezone y mezclar la del servidor con UTC sin decidirlo es como se manda un recordatorio
     * con cinco horas de desfase.
     */
    @Bean
    Clock reloj(SchedulingProperties propiedades) {
        return Clock.system(propiedades.zona());
    }
}
