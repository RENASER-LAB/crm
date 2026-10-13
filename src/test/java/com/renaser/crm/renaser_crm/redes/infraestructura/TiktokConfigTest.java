package com.renaser.crm.renaser_crm.redes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;

import com.renaser.crm.renaser_crm.redes.TiktokProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.AutorizacionTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorTiktok;

/**
 * Qué TikTok se arma según {@code renaser.redes.tiktok.modo} (specs/007, T019; research R5), y que el
 * registro de arranque dice el modo y qué falta sin enseñar ningún valor. Todos los valores son inventados
 * y la clave de cifrado se genera aquí.
 */
@ExtendWith(OutputCaptureExtension.class)
class TiktokConfigTest {

    private static final String CLIENTE = "CLIENTE-DE-PRUEBA";
    private static final String SECRETO = "SECRETO-DE-PRUEBA-123";
    private static final String CLAVE_CIFRADO = clave();

    private static String clave() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Configuration
    @EnableConfigurationProperties(TiktokProperties.class)
    static class Propiedades {
    }

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(Propiedades.class, TiktokConfig.class)
            .withBean(Clock.class, Clock::systemUTC);

    private static final String[] APP_COMPLETA = {
            "renaser.redes.tiktok.modo=tiktok",
            "renaser.redes.tiktok.client-key=" + CLIENTE,
            "renaser.redes.tiktok.client-secret=" + SECRETO,
            "renaser.redes.tiktok.redirect-uri=https://crm.prueba/api/redes/tiktok/callback",
            "renaser.redes.tiktok.clave-cifrado=" + CLAVE_CIFRADO};

    @Test
    @DisplayName("sin modo, apagado: producción nunca enseña la cuenta ficticia por descuido, ni llama a TikTok")
    void porDefectoApagado(CapturedOutput salida) {
        contexto.run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c).getBean(AutorizacionTiktok.class).isInstanceOf(TiktokSinApp.class);
            assertThatThrownBy(() -> c.getBean(AutorizacionTiktok.class).urlAutorizacion("s"))
                    .isInstanceOf(FalloTiktok.SinApp.class);
        });
        assertThat(salida.getAll()).contains("redes.tiktok.modo=apagado").doesNotContain("modo=fake");
    }

    @Test
    @DisplayName("modo fake: el falso, que es a la vez la autorización y el lector, sin llamar a TikTok")
    void fake(CapturedOutput salida) {
        contexto.withPropertyValues("renaser.redes.tiktok.modo=fake").run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c).getBean(AutorizacionTiktok.class).isInstanceOf(TiktokFalso.class);
            assertThat(c.getBean(LectorTiktok.class)).isSameAs(c.getBean(AutorizacionTiktok.class));
            assertThat(c.getBean(AutorizacionTiktok.class).urlAutorizacion("s")).startsWith("/api/redes/tiktok/callback?");
        });
        assertThat(salida.getAll()).contains("redes.tiktok.modo=fake").contains("clave temporal");
    }

    @Test
    @DisplayName("el falso sigue la ruta de la dirección de vuelta configurada")
    void falsoConOtraRuta() {
        contexto.withPropertyValues("renaser.redes.tiktok.modo=fake",
                        "renaser.redes.tiktok.redirect-uri=https://crm.prueba/otra/vuelta")
                .run(c -> assertThat(c.getBean(AutorizacionTiktok.class).urlAutorizacion("s"))
                        .startsWith("/otra/vuelta?"));
    }

    @Test
    @DisplayName("modo apagado: arranca y todo responde SinApp")
    void apagado(CapturedOutput salida) {
        contexto.withPropertyValues("renaser.redes.tiktok.modo=apagado").run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c).getBean(AutorizacionTiktok.class).isInstanceOf(TiktokSinApp.class);
            assertThatThrownBy(() -> c.getBean(LectorTiktok.class).perfil("x")).isInstanceOf(FalloTiktok.SinApp.class);
        });
        assertThat(salida.getAll()).contains("redes.tiktok.modo=apagado");
    }

    @Test
    @DisplayName("modo tiktok sin la app: arranca igual, SinApp, y el registro dice qué falta sin ningún valor (FR-013)")
    void tiktokSinApp(CapturedOutput salida) {
        contexto.withPropertyValues("renaser.redes.tiktok.modo=tiktok", "renaser.redes.tiktok.client-key=" + CLIENTE,
                "renaser.redes.tiktok.redirect-uri=http://crm.prueba/api/redes/tiktok/callback").run(c -> {
                    assertThat(c).hasNotFailed();
                    assertThat(c).getBean(AutorizacionTiktok.class).isInstanceOf(TiktokSinApp.class);
                    assertThatThrownBy(() -> c.getBean(AutorizacionTiktok.class).urlAutorizacion("s"))
                            .isInstanceOf(FalloTiktok.SinApp.class);
                });
        assertThat(salida.getAll())
                .contains("redes.tiktok.modo=tiktok sin la app completa")
                .contains("RENASER_REDES_TIKTOK_CLIENT_SECRET vacía")
                .contains("RENASER_REDES_TIKTOK_REDIRECT_URI tiene que empezar por https://")
                .contains("RENASER_REDES_TIKTOK_CLAVE_CIFRADO vacía")
                .doesNotContain(CLIENTE)
                .doesNotContain("http://crm.prueba");
    }

    @Test
    @DisplayName("modo tiktok con la app completa: hasta T017 sigue SinApp, y el registro lo dice sin ningún secreto")
    void tiktokConApp(CapturedOutput salida) {
        contexto.withPropertyValues(APP_COMPLETA).run(c -> {
            assertThat(c).hasNotFailed();
            // T017 cambia esto por TiktokApi, después del sondeo real (T009).
            assertThat(c).getBean(AutorizacionTiktok.class).isInstanceOf(TiktokSinApp.class);
        });
        assertThat(salida.getAll()).contains("redes.tiktok.modo=tiktok (connect=3000 ms, read=10000 ms, videos=40)")
                .contains("T017").doesNotContain(CLIENTE).doesNotContain(SECRETO).doesNotContain(CLAVE_CIFRADO);
    }

    @Test
    @DisplayName("con la clave de cifrado configurada, el cifrado la usa: lo cifrado sobrevive a otro arranque")
    void cifradoConClave(CapturedOutput salida) {
        String[] cifrado = new String[1];
        contexto.withPropertyValues(APP_COMPLETA)
                .run(c -> cifrado[0] = c.getBean(CifradoDeTokens.class).cifrar("ACCESO-DE-PRUEBA-456", "open-id"));
        contexto.withPropertyValues(APP_COMPLETA)
                .run(c -> assertThat(c.getBean(CifradoDeTokens.class).descifrar(cifrado[0], "open-id"))
                        .isEqualTo("ACCESO-DE-PRUEBA-456"));
        assertThat(salida.getAll()).doesNotContain("clave temporal").doesNotContain(CLAVE_CIFRADO);
    }

    @Test
    @DisplayName("sin clave de cifrado, una temporal: lo cifrado no sobrevive a otro arranque")
    void cifradoTemporal() {
        String[] cifrado = new String[1];
        contexto.run(c -> cifrado[0] = c.getBean(CifradoDeTokens.class).cifrar("ACCESO-DE-PRUEBA-456", "open-id"));
        contexto.run(c -> assertThatThrownBy(() -> c.getBean(CifradoDeTokens.class).descifrar(cifrado[0], "open-id"))
                .isInstanceOf(CifradoDeTokens.Indescifrable.class));
    }
}
