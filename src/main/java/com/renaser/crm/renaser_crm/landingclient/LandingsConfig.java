package com.renaser.crm.renaser_crm.landingclient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import tools.jackson.databind.ObjectMapper;

/**
 * Qué generador de landings usa el CRM ({@link GeneradorLandingsPropiedades#modo()}): el de verdad por HTTP, el
 * de mentira (que sube una landing mínima) o ninguno. Sin decir nada, el de mentira solo en {@code dev} y
 * {@code test}: en producción, sin configurar, el borrador falla con «no está encendido» en vez de subir una
 * landing de mentira.
 */
@Configuration
class LandingsConfig {

    private static final Logger log = LoggerFactory.getLogger(LandingsConfig.class);

    @Bean
    GeneradorLandings generadorLandings(GeneradorLandingsPropiedades propiedades, Environment entorno,
                                        ObjectMapper json,
                                        ObjectProvider<GeneradorLandingsFalso.Subida> subida) {
        String modo = propiedades.modo();
        if (modo == null) {
            List<String> perfiles = List.of(entorno.getActiveProfiles());
            modo = perfiles.contains("dev") || perfiles.contains("test") ? "fake" : "apagado";
        }
        log.info("landings.generador modo={} url={}", modo, propiedades.url());
        if ("http".equals(modo) && propiedades.url() == null) {
            log.warn("landings.generador modo=http sin RENASER_LANDINGS_URL: cada borrador dirá que no está encendido");
        }
        return switch (modo) {
            // HTTP/1.1: el panel es Node (Fastify) sin TLS; así no se intenta el «upgrade» a h2c en cada pedido.
            case "http" -> new GeneradorLandingsHttp(HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(3))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build(), json, propiedades);
            // La subida la pone el módulo de campañas (SubidaDeLandingFalsa): este módulo no depende de él.
            case "fake" -> new GeneradorLandingsFalso((varianteId, nombre, html) ->
                    subida.getObject().subir(varianteId, nombre, html));
            default -> new GeneradorLandingsApagado();
        };
    }

    /** Sin generador: cada borrador de landing falla al instante, con un motivo que se entiende. */
    static final class GeneradorLandingsApagado implements GeneradorLandings {

        @Override
        public Trabajo crear(Pedido pedido) {
            throw new NoDisponible(GeneradorLandingsHttp.APAGADO);
        }

        @Override
        public Avance avance(String trabajoId) {
            throw new NoDisponible(GeneradorLandingsHttp.APAGADO);
        }

        @Override
        public void publicar(Trabajo trabajo) {
            throw new NoDisponible(GeneradorLandingsHttp.APAGADO);
        }
    }
}
