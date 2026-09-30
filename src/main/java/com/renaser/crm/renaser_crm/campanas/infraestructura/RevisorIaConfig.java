package com.renaser.crm.renaser_crm.campanas.infraestructura;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.revision.RevisorIa;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Mismo interruptor que el resto del agente: {@code renaser.agente.modo}. */
@Configuration
class RevisorIaConfig {

    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    RevisorIa revisorIaHttp(CampanasProperties propiedades,
                            @Value("${renaser.agente.base-url:http://localhost:8000}") String baseUrl) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(3));
        fabrica.setReadTimeout(Duration.ofMillis(propiedades.revisionTimeoutMs()));
        return new RevisorIaHttp(RestClient.builder().requestFactory(fabrica).build(), baseUrl);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    RevisorIa revisorIaFalso() {
        return new RevisorIaFalso();
    }
}
