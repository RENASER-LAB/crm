package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorrectorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneradorFondos;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * El redactor del flyer, el corrector del chat y el generador de fondos, con el mismo interruptor que
 * el resto del agente: {@code renaser.agente.modo} ({@code fake} por defecto, {@code http} en
 * producción).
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

    /** El chat del flyer (T064): el mismo presupuesto que el redactor, 45 s en el agente y 50 s aquí. */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    CorrectorFlyer correctorFlyerHttp(CampanasProperties propiedades,
                                      @Value("${renaser.agente.base-url:http://localhost:8000}") String baseUrl) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(3));
        fabrica.setReadTimeout(Duration.ofMillis(propiedades.flyers().redaccionTimeoutMs()));
        return new CorrectorFlyerHttp(RestClient.builder().requestFactory(fabrica).build(), baseUrl);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    CorrectorFlyer correctorFlyerFalso() {
        return new CorrectorFlyerFalso();
    }

    /**
     * El fondo con IA (T042): apagado salvo con {@code renaser.campanas.flyers.fondos-ia=true}. Encendido,
     * el degradado de prueba en local y OpenAI en producción, con el mismo interruptor que el agente.
     */
    @Bean
    GeneradorFondos generadorFondos(CampanasProperties propiedades,
                                    @Value("${renaser.agente.modo:fake}") String modo) {
        if (!propiedades.flyers().fondosIa()) {
            return new GeneradorFondosApagado();
        }
        if (!"http".equals(modo)) {
            return new GeneradorFondosFalso();
        }
        CampanasProperties.Fondos fondos = propiedades.flyers().fondos();
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(5));
        fabrica.setReadTimeout(Duration.ofMillis(fondos.timeoutMs()));
        return new GeneradorFondosOpenAi(RestClient.builder().requestFactory(fabrica).build(), fondos);
    }
}
