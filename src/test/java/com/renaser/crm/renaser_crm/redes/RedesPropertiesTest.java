package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** La configuración de Redes sociales (specs/006, T002). */
class RedesPropertiesTest {

    private static final String CLAVE = "CLAVE-DE-PRUEBA-123";

    private static RedesProperties enlazar(Map<String, String> valores) {
        return new Binder(new MapConfigurationPropertySource(valores))
                .bindOrCreate("renaser.redes", RedesProperties.class);
    }

    @Test
    @DisplayName("sin nada configurado: modo fake, sin clave, v26.0 y los tiempos de espera de siempre")
    void porDefecto() {
        RedesProperties p = enlazar(Map.of());

        assertThat(p.modo()).isEqualTo("fake");
        assertThat(p.conMeta()).isFalse();
        assertThat(p.meta().tieneClave()).isFalse();
        assertThat(p.meta().graphVersion()).isEqualTo("v26.0");
        assertThat(p.meta().cuentaPorDefecto()).isEmpty();
        assertThat(p.meta().connectTimeoutMs()).isEqualTo(3_000);
        assertThat(p.meta().readTimeoutMs()).isEqualTo(10_000);
    }

    @Test
    @DisplayName("enlaza los nombres de application.yaml y quita los espacios de la clave")
    void enlaza() {
        RedesProperties p = enlazar(Map.of(
                "renaser.redes.modo", "meta",
                "renaser.redes.meta.token", "  " + CLAVE + "\n",
                "renaser.redes.meta.graph-version", "v27.0",
                "renaser.redes.meta.cuenta-por-defecto", "17841400000000000",
                "renaser.redes.meta.read-timeout-ms", "15000"));

        assertThat(p.conMeta()).isTrue();
        assertThat(p.meta().token()).isEqualTo(CLAVE);
        assertThat(p.meta().graphVersion()).isEqualTo("v27.0");
        assertThat(p.meta().cuentaPorDefecto()).isEqualTo("17841400000000000");
        assertThat(p.meta().readTimeoutMs()).isEqualTo(15_000);
    }

    @Test
    @DisplayName("la clave nunca sale en el texto de la configuración (FR-005)")
    void toStringSinClave() {
        RedesProperties p = enlazar(Map.of("renaser.redes.modo", "meta", "renaser.redes.meta.token", CLAVE));

        assertThat(p.toString()).doesNotContain(CLAVE).contains("***");
        assertThat(p.meta().toString()).doesNotContain(CLAVE);
        assertThat(enlazar(Map.of()).meta().toString()).contains("(vacía)");
    }
}
