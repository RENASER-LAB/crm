package com.renaser.crm.renaser_crm.shared;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Infraestructura común de P2: reloj inyectable (los tests lo sustituyen), zona por defecto de los
 * eventos y activación del planificador para el job de {@code NO_SHOW}.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(RenaserProperties.class)
public class RenaserConfig {

    @Bean
    public Clock reloj() {
        return Clock.systemUTC();
    }

    /** Zona en la que se interpretan {@code fecha}, {@code inicio} y {@code fin} del vault. */
    @Bean
    public ZoneId zonaEvento(RenaserProperties propiedades) {
        return ZoneId.of(propiedades.zonaHoraria());
    }
}
