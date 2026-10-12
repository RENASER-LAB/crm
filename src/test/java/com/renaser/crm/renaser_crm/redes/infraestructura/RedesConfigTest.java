package com.renaser.crm.renaser_crm.redes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;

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
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Clave;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Qué lector se arma según {@code renaser.redes.modo} (specs/006, T008). */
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
        contexto.run(c -> assertThat(c).getBean(LectorInstagram.class).isInstanceOf(LectorInstagramFalso.class));
    }

    @Test
    @DisplayName("modo meta sin clave arranca igual y el estado dice que falta")
    void metaSinClave() {
        contexto.withPropertyValues("renaser.redes.modo=meta").run(c -> {
            assertThat(c).hasNotFailed();
            LectorInstagram lector = c.getBean(LectorInstagram.class);
            assertThat(lector).isInstanceOf(LectorInstagramMeta.class);
            assertThat(lector.estadoClave().clave()).isEqualTo(Clave.FALTA);
        });
    }

    @Test
    @DisplayName("modo meta con clave: el registro de arranque no la muestra")
    void metaConClave(CapturedOutput salida) {
        contexto.withPropertyValues("renaser.redes.modo=meta", "renaser.redes.meta.token=" + CLAVE)
                .run(c -> assertThat(c).getBean(LectorInstagram.class).isInstanceOf(LectorInstagramMeta.class));
        assertThat(salida.getAll()).contains("redes.modo=meta").doesNotContain(CLAVE);
    }
}
