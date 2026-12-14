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
import com.renaser.crm.renaser_crm.agentclient.fake.FakeAnalistaDeProyecto;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAnalistaDeProyecto;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto;

/** Fake ⇄ real del agente: configuración ({@code renaser.agente.modo}), no código. */
@Configuration
public class AgenteConfig {

    private static final Logger log = LoggerFactory.getLogger(AgenteConfig.class);

    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    AgentClient fakeAgentClient() {
        log.warn("agente.modo=fake - las ayudas de IA responden textos de prueba o vacío");
        return new FakeAgentClient();
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    AgentClient httpAgentClient(AgenteProperties propiedades,
                                @Value("${renaser.agente.consola-timeout-ms:30000}") int consolaTimeoutMs,
                                @Value("${renaser.agente.mensaje-libre-timeout-ms:4000}") int mensajeLibreTimeoutMs) {
        log.info("agente.modo=http url={} connectMs={} consolaTimeoutMs={} mensajeLibreTimeoutMs={}",
                propiedades.baseUrl(), propiedades.connectTimeoutMs(), consolaTimeoutMs, mensajeLibreTimeoutMs);

        // La consola (resumir, redactar) espera a una persona: margen de lectura amplio.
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

        return new HttpAgentClient(RestClient.builder().requestFactory(consola).build(),
                RestClient.builder().requestFactory(libres).build(), propiedades);
    }

    /** El Analista de Proyecto (spec 028) en {@code dev} y pruebas: un reporte armado con las mismas cifras, sin IA. */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    AnalistaDeProyecto fakeAnalistaDeProyecto() {
        return new FakeAnalistaDeProyecto();
    }

    /** El Analista de Seguimiento (spec 031) en {@code dev} y pruebas: reconoce unas frases a mano, sin IA. */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    com.renaser.crm.renaser_crm.shared.ports.AnalistaDeSeguimiento fakeAnalistaDeSeguimiento() {
        return new com.renaser.crm.renaser_crm.agentclient.fake.FakeAnalistaDeSeguimiento();
    }

    /** El Analista de Seguimiento real: lo llama el trabajo en segundo plano, con el mismo margen de lectura que el de Proyecto. */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    com.renaser.crm.renaser_crm.shared.ports.AnalistaDeSeguimiento httpAnalistaDeSeguimiento(AgenteProperties propiedades,
            @Value("${renaser.agentes.timeout-min:15}") int timeoutMin) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        fabrica.setReadTimeout(Duration.ofMinutes(Math.max(1, timeoutMin)));
        return new com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAnalistaDeSeguimiento(
                RestClient.builder().requestFactory(fabrica).build(), propiedades);
    }

    /**
     * El Analista de Proyecto real. Lo llama un trabajo en segundo plano, así que la lectura espera minutos
     * ({@code renaser.agentes.timeout-min}, 15 por defecto): el modelo piensa con esfuerzo alto.
     */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    AnalistaDeProyecto httpAnalistaDeProyecto(AgenteProperties propiedades,
                                              @Value("${renaser.agentes.timeout-min:15}") int timeoutMin) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        fabrica.setReadTimeout(Duration.ofMinutes(Math.max(1, timeoutMin)));
        return new HttpAnalistaDeProyecto(RestClient.builder().requestFactory(fabrica).build(), propiedades);
    }

    /** El redactor del informe del coach (spec 043) en {@code dev} y pruebas: cambios armados con las mismas cifras, sin IA. */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme fakeRedactorDelInforme() {
        return new com.renaser.crm.renaser_crm.agentclient.fake.FakeRedactorDelInforme();
    }

    /** El redactor real: lo llama un trabajo en segundo plano, con el mismo margen de lectura que el Analista de Proyecto. */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme httpRedactorDelInforme(AgenteProperties propiedades,
            @Value("${renaser.agentes.timeout-min:15}") int timeoutMin, @Value("${renaser.agente.token:}") String token) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        fabrica.setReadTimeout(Duration.ofMinutes(Math.max(1, timeoutMin)));
        return new com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpRedactorDelInforme(
                RestClient.builder().requestFactory(fabrica).build(), propiedades, token);
    }

    /** El analista de contenido (spec 050) en {@code dev} y pruebas: un texto armado sin IA y sin números. */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "fake", matchIfMissing = true)
    com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido fakeAnalistaDeContenido() {
        return new com.renaser.crm.renaser_crm.agentclient.fake.FakeAnalistaDeContenido();
    }

    /** El analista de contenido real: lo llama un trabajo en segundo plano, con el mismo margen de lectura que el Analista de Proyecto. */
    @Bean
    @ConditionalOnProperty(name = "renaser.agente.modo", havingValue = "http")
    com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido httpAnalistaDeContenido(AgenteProperties propiedades,
            @Value("${renaser.agentes.timeout-min:15}") int timeoutMin, @Value("${renaser.agente.token:}") String token) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        fabrica.setReadTimeout(Duration.ofMinutes(Math.max(1, timeoutMin)));
        return new com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAnalistaDeContenido(
                RestClient.builder().requestFactory(fabrica).build(), propiedades, token);
    }
}
