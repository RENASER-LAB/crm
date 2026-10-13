package com.renaser.crm.renaser_crm.redes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;

import com.renaser.crm.renaser_crm.redes.RedesProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Clave;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Qué lector se arma según {@code renaser.redes.modo} (specs/006, T008). Desde la 008 (T028), también el de
 * Facebook: los dos falsos o los dos reales, nunca mezclados.
 */
@ExtendWith(OutputCaptureExtension.class)
class RedesConfigTest {

    private static final String CLAVE = "CLAVE-DE-PRUEBA-123";

    @Configuration
    @EnableConfigurationProperties(RedesProperties.class)
    static class Propiedades {
    }

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(Propiedades.class, RedesConfig.class)
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(ObjectMapper.class, () -> JsonMapper.builder().build());

    @Test
    @DisplayName("sin modo, el falso: nunca se llama a Meta por descuido")
    void porDefectoFalso() {
        contexto.run(c -> {
            assertThat(c).getBean(LectorInstagram.class).isInstanceOf(LectorInstagramFalso.class);
            assertThat(c).getBean(LectorFacebook.class).isInstanceOf(LectorFacebookFalso.class);
            assertThat(c).doesNotHaveBean(ClienteGraphMeta.class);
        });
    }

    @Test
    @DisplayName("specs/008: modo fake explícito, como en dev, arma los dos falsos")
    void fakeExplicito() {
        contexto.withPropertyValues("renaser.redes.modo=fake").run(c -> {
            assertThat(c).getBean(LectorInstagram.class).isInstanceOf(LectorInstagramFalso.class);
            assertThat(c).getBean(LectorFacebook.class).isInstanceOf(LectorFacebookFalso.class);
        });
    }

    @Test
    @DisplayName("modo meta sin clave arranca igual y el estado dice que falta")
    void metaSinClave() {
        contexto.withPropertyValues("renaser.redes.modo=meta").run(c -> {
            assertThat(c).hasNotFailed();
            LectorInstagram lector = c.getBean(LectorInstagram.class);
            assertThat(lector).isInstanceOf(LectorInstagramMeta.class);
            assertThat(lector.estadoClave().clave()).isEqualTo(Clave.FALTA);
            assertThat(c).getBean(LectorFacebook.class).isInstanceOf(LectorFacebookMeta.class);
            assertThatThrownBy(() -> c.getBean(LectorFacebook.class).paginas()).isInstanceOf(FalloMeta.SinClave.class);
        });
    }

    @Test
    @DisplayName("modo meta con clave: el registro de arranque no la muestra")
    void metaConClave(CapturedOutput salida) {
        contexto.withPropertyValues("renaser.redes.modo=meta", "renaser.redes.meta.token=" + CLAVE)
                .run(c -> {
                    assertThat(c).getBean(LectorInstagram.class).isInstanceOf(LectorInstagramMeta.class);
                    assertThat(c).getBean(LectorFacebook.class).isInstanceOf(LectorFacebookMeta.class);
                    assertThat(c).hasSingleBean(ClienteGraphMeta.class);
                });
        assertThat(salida.getAll()).contains("redes.modo=meta").doesNotContain(CLAVE);
    }
}
