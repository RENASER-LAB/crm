package com.renaser.crm.renaser_crm.landingclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

/**
 * Qué generador queda según el despliegue: el compose pasa {@code RENASER_LANDINGS_MODO} vacío en una instancia sin
 * el perfil {@code landings} (queda apagado, con su mensaje claro) y {@code http} cuando el perfil está.
 */
class LandingsConfigTest {

    private static GeneradorLandings generador(String modo, String url, String... perfiles) {
        MockEnvironment entorno = new MockEnvironment();
        entorno.setActiveProfiles(perfiles);
        return new LandingsConfig().generadorLandings(
                new GeneradorLandingsPropiedades(modo, url, null, null, null, null, null), entorno,
                JsonMapper.builder().build(),
                new StaticListableBeanFactory().getBeanProvider(GeneradorLandingsFalso.Subida.class));
    }

    @Test
    @DisplayName("modo vacío fuera de dev/test: apagado, y el borrador dice «no está encendido»")
    void vacioEsApagado() {
        GeneradorLandings g = generador("", "http://landings:8790");

        assertThat(g).isInstanceOf(LandingsConfig.GeneradorLandingsApagado.class);
        assertThatThrownBy(() -> g.crear(null))
                .isInstanceOf(GeneradorLandings.NoDisponible.class)
                .hasMessage(GeneradorLandingsHttp.APAGADO);
    }

    @Test
    @DisplayName("modo http: el cliente HTTP hacia el panel")
    void http() {
        assertThat(generador("http", "http://landings:8790")).isInstanceOf(GeneradorLandingsHttp.class);
    }

    @Test
    @DisplayName("sin modo en dev o test: el de mentira")
    void falsoEnDev() {
        assertThat(generador(null, null, "dev")).isInstanceOf(GeneradorLandingsFalso.class);
    }
}
