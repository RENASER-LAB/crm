package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.renaser.crm.renaser_crm.redes.analisis.AnalisisProperties;
import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteGraphMeta;

/**
 * Fake ⇄ real del lector del análisis, con el mismo interruptor que el resto de Redes ({@code renaser.redes.modo}): el
 * real usa el único cliente de Meta del módulo, {@link ClienteGraphMeta}, y esta clase no toca ningún cliente HTTP.
 */
@Configuration
public class AnalisisConfig {

    private static final Logger log = LoggerFactory.getLogger(AnalisisConfig.class);

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.modo", havingValue = "fake", matchIfMissing = true)
    LectorDeContenidoFalso lectorDeContenidoFalso(Clock reloj, AnalisisProperties propiedades) {
        log.warn("redes.modo=fake - cuentas de prueba para el análisis de contenido, sin llamar a Meta");
        return new LectorDeContenidoFalso(reloj, propiedades.falsoFallaEn());
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.redes.modo", havingValue = "meta")
    LectorDeContenidoMeta lectorDeContenidoMeta(ClienteGraphMeta clienteGraphMeta) {
        return new LectorDeContenidoMeta(clienteGraphMeta);
    }

    /** Sin salir a internet: las imágenes del lector falso no existen. */
    @Bean
    @ConditionalOnProperty(name = "renaser.redes.modo", havingValue = "fake", matchIfMissing = true)
    DescargadorFalso descargadorFalso() {
        return new DescargadorFalso();
    }

    /** El de producción: HTTPS, solo los CDN de Meta, sin redirecciones, 10 s y 5 MB. */
    @Bean
    @ConditionalOnProperty(name = "renaser.redes.modo", havingValue = "meta")
    DescargadorHttps descargadorHttps() {
        return DescargadorHttps.deProduccion();
    }
}
