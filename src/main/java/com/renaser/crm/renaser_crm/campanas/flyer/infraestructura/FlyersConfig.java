package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * El redactor del flyer, con el mismo interruptor que el resto del agente: {@code renaser.agente.modo}
 * ({@code fake} por defecto, {@code http} en producción).
 */
@Configuration
class FlyersConfig {

    /**
     * El agente tiene 45 s de presupuesto y, si se le acaban, contesta «no disponible» con su motivo.
     * El CRM espera un poco más para recibir esa respuesta en vez de cortar antes y perder el motivo.
     */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    RedactorFlyer redactorFlyerHttp(CampanasProperties propiedades,
                                    @Value("${renaser.agente.base-url:http://localhost:8000}") String baseUrl) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(3));
        fabrica.setReadTimeout(Duration.ofMillis(propiedades.flyers().redaccionTimeoutMs()));
        return new RedactorFlyerHttp(RestClient.builder().requestFactory(fabrica).build(), baseUrl);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    RedactorFlyer redactorFlyerFalso() {
        return new RedactorFlyerFalso();
    }
}
