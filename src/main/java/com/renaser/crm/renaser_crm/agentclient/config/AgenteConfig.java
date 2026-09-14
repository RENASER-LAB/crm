package com.renaser.crm.renaser_crm.agentclient.config;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    AgentClient httpAgentClient(AgenteProperties propiedades, CanalMetricas metricas) {
        log.info("agente.modo=http url={} timeoutMs={} (connect={} read={})",
                propiedades.urlInvoke(), propiedades.timeoutMs(),
                propiedades.connectTimeoutMs(), propiedades.readTimeoutMs());

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(propiedades.readTimeoutMs()));

        return new HttpAgentClient(RestClient.builder().requestFactory(factory).build(),
                propiedades, metricas);
    }
}
