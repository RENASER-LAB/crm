package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.renaser.crm.renaser_crm.redes.automatizacion.AutomatizacionProperties;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.CifradoRedes;

import tools.jackson.databind.ObjectMapper;

/**
 * Fake ⇄ real de las automatizaciones de redes por configuración ({@code renaser.redes.automatizacion.modo}),
 * nunca por código (principio VI). El falso es el valor por defecto: dev y pruebas no llaman a Meta ni al
 * portero.
 */
@Configuration
public class AutomatizacionConfig {

    private static final Logger log = LoggerFactory.getLogger(AutomatizacionConfig.class);

    @Bean
    CifradoRedes cifradoRedes(AutomatizacionProperties p) {
        if (p.falso() && !AutomatizacionProperties.hay(p.claveCifrado())) {
            log.warn("redes.automatizacion.modo=fake sin clave de cifrado - claves temporales, no sobreviven a un reinicio");
        }
        return CifradoRedes.desde(p.claveCifrado(), p.claveTransito(), p.falso());
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.automatizacion.modo", havingValue = "fake", matchIfMissing = true)
    FalsoOAuthMeta oauthMetaFalso(Clock reloj) {
        log.warn("redes.automatizacion.modo=fake - Meta de mentira, sin llamar a la red");
        return new FalsoOAuthMeta(reloj);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.automatizacion.modo", havingValue = "meta")
    ClienteOAuthMeta oauthMetaReal(AutomatizacionProperties p, ObjectMapper json, Clock reloj) {
        log.info("redes.automatizacion.modo=meta graphVersion={}", p.graphVersion());
        return ClienteOAuthMeta.paraMeta(p, json, reloj);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.automatizacion.modo", havingValue = "fake", matchIfMissing = true)
    PorteroFalso porteroFalso(ObjectMapper json, Clock reloj) {
        return new PorteroFalso(json, reloj);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.automatizacion.modo", havingValue = "meta")
    ClientePortero porteroReal(AutomatizacionProperties p, ObjectMapper json) {
        return ClientePortero.para(p, json);
    }
}
