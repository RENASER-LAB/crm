package com.renaser.crm.renaser_crm.tablero.infraestructura;

import com.renaser.crm.renaser_crm.tablero.aplicacion.LecturaDeGastoMeta;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/** Falso ⇄ Graph de la lectura de gasto: configuración ({@code renaser.tablero.gasto-meta.modo}), no código. Por defecto el falso: nada sale a la red. */
@Configuration
class GastoMetaConfig {

    @Bean
    @ConditionalOnProperty(name = "renaser.tablero.gasto-meta.modo", havingValue = "fake", matchIfMissing = true)
    GastoMetaFalso gastoMetaFalso() {
        return new GastoMetaFalso();
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.tablero.gasto-meta.modo", havingValue = "graph")
    LecturaDeGastoMeta gastoMetaGraph(ObjectMapper json, @Value("${renaser.marcas.meta.base-url:https://graph.facebook.com/v21.0}") String base,
                                      @Value("${renaser.marcas.meta.token:}") String token) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(5));
        fabrica.setReadTimeout(Duration.ofSeconds(30));
        return new GastoMetaGraph(RestClient.builder().requestFactory(fabrica).build(), base, token, json);
    }
}
