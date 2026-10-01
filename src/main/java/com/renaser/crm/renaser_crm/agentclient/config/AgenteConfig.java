package com.renaser.crm.renaser_crm.agentclient.config;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.agentclient.fake.FakeAgentClient;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;

/** Fake ⇄ real del agente: configuración ({@code renaser.agente.modo}), no código. */
@Configuration
public class AgenteConfig {

    private static final Logger log = LoggerFactory.getLogger(AgenteConfig.class);

    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    AgentClient fakeAgentClient() {
        log.warn("agente.modo=fake - todas las consultas terminan en handoff");
        return new FakeAgentClient();
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    AgentClient httpAgentClient(AgenteProperties propiedades, CanalMetricas metricas,
                                @Value("${renaser.agente.consola-timeout-ms:30000}") int consolaTimeoutMs,
                                @Value("${renaser.agente.mensaje-libre-timeout-ms:4000}") int mensajeLibreTimeoutMs) {
        log.info("agente.modo=http url={} timeoutMs={} (connect={} read={}) consolaTimeoutMs={}",
                propiedades.urlInvoke(), propiedades.timeoutMs(),
                propiedades.connectTimeoutMs(), propiedades.readTimeoutMs(), consolaTimeoutMs);

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(propiedades.readTimeoutMs()));

        // La consola (resumir, redactar) no tiene el presupuesto de 5 s de WhatsApp: espera una
        // persona, y el modelo redacta en vez de elegir una intención.
        SimpleClientHttpRequestFactory consola = new SimpleClientHttpRequestFactory();
        consola.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        consola.setReadTimeout(Duration.ofMillis(Math.max(1, consolaTimeoutMs)));

        // Los recordatorios como texto libre: presupuesto duro y corto. La agenda no espera y, si
        // el agente no llega a tiempo, sale el texto de respaldo con los mismos datos.
        int libreTotal = Math.max(2, mensajeLibreTimeoutMs);
        int libreConexion = Math.min(propiedades.connectTimeoutMs(), libreTotal / 4);
        SimpleClientHttpRequestFactory libres = new SimpleClientHttpRequestFactory();
        libres.setConnectTimeout(Duration.ofMillis(Math.max(1, libreConexion)));
        libres.setReadTimeout(Duration.ofMillis(Math.max(1, libreTotal - libreConexion)));

        return new HttpAgentClient(RestClient.builder().requestFactory(factory).build(),
                RestClient.builder().requestFactory(consola).build(),
                RestClient.builder().requestFactory(libres).build(), propiedades, metricas);
    }
}
