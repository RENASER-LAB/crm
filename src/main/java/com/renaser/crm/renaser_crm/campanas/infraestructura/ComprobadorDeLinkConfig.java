package com.renaser.crm.renaser_crm.campanas.infraestructura;

import com.renaser.crm.renaser_crm.campanas.aplicacion.ComprobadorDeLink;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** {@code renaser.campanas.comprobar-link}: {@code http} (por defecto) o {@code falso} (dev y pruebas). */
@Configuration
class ComprobadorDeLinkConfig {

    @Bean
    @ConditionalOnProperty(name = "renaser.campanas.comprobar-link", havingValue = "http", matchIfMissing = true)
    ComprobadorDeLink comprobadorDeLinkHttp() {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(4));
        fabrica.setReadTimeout(Duration.ofSeconds(8));
        return new ComprobadorDeLinkHttp(RestClient.builder().requestFactory(fabrica).build());
    }

    /** Dice que abrió: en local los dominios de las landings no resuelven. */
    @Bean
    @ConditionalOnProperty(name = "renaser.campanas.comprobar-link", havingValue = "falso")
    ComprobadorDeLink comprobadorDeLinkFalso() {
        return (url, codigo) -> ComprobadorDeLink.Resultado.ABRIO;
    }
}
