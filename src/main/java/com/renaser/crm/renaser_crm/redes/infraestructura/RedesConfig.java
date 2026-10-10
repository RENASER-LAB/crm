package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Fake ⇄ real del lector de Instagram: configuración ({@code renaser.redes.modo}), no código, igual que
 * {@code AgenteConfig}. El real, contra Meta, llega con T008.
 */
@Configuration
public class RedesConfig {

    private static final Logger log = LoggerFactory.getLogger(RedesConfig.class);

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.modo", havingValue = "fake", matchIfMissing = true)
    LectorInstagramFalso lectorInstagramFalso(Clock reloj) {
        log.warn("redes.modo=fake - cuentas de Instagram de prueba, sin llamar a Meta");
        return new LectorInstagramFalso(reloj);
    }
}
