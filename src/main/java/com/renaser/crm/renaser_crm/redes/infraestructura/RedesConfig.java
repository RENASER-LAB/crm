package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.redes.RedesProperties;

import tools.jackson.databind.ObjectMapper;

/**
 * Fake ⇄ real del lector de Instagram: configuración ({@code renaser.redes.modo}), no código, igual que
 * {@code AgenteConfig}. A diferencia de WhatsApp, {@code meta} sin clave no impide arrancar: la sección
 * dice que falta (spec, casos borde).
 */
@Configuration
public class RedesConfig {

    private static final Logger log = LoggerFactory.getLogger(RedesConfig.class);

    /** La Graph API. La versión sale de {@code renaser.redes.meta.graph-version}. */
    static final String GRAPH = "https://graph.facebook.com";

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.modo", havingValue = "fake", matchIfMissing = true)
    LectorInstagramFalso lectorInstagramFalso(Clock reloj) {
        log.warn("redes.modo=fake - cuentas de Instagram de prueba, sin llamar a Meta");
        return new LectorInstagramFalso(reloj);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.modo", havingValue = "meta")
    LectorInstagramMeta lectorInstagramMeta(RedesProperties propiedades, ObjectMapper json) {
        RedesProperties.Meta meta = propiedades.meta();
        // Nunca la clave: solo si la hay.
        if (meta.tieneClave()) {
            log.info("redes.modo=meta graphVersion={} (connect={} ms, read={} ms)", meta.graphVersion(),
                    meta.connectTimeoutMs(), meta.readTimeoutMs());
        } else {
            log.warn("redes.modo=meta sin RENASER_REDES_META_TOKEN - la sección Redes sociales dirá que falta la clave");
        }
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(meta.connectTimeoutMs()));
        fabrica.setReadTimeout(Duration.ofMillis(meta.readTimeoutMs()));
        return new LectorInstagramMeta(RestClient.builder().requestFactory(fabrica).build(),
                GRAPH + "/" + meta.graphVersion(), meta, json, Duration.ofSeconds(2));
    }
}
