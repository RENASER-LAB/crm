package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.unit.DataSize;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties.Flyers;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties.Precio;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties.Tarifa;

/** La configuración del flyer: el fondo con IA, el techo de subida y la tarifa de cada modelo. */
class CampanasPropertiesTest {

    private static final Precio PICO = new Precio(new BigDecimal("0.30"), new BigDecimal("0.006"),
            new BigDecimal("1.20"));
    private static final Precio VALLE = new Precio(new BigDecimal("0.15"), new BigDecimal("0.003"),
            new BigDecimal("0.60"));

    @Test
    @DisplayName("sin configuración, el fondo con IA va apagado y ningún modelo tiene tarifa")
    void porDefecto() {
        Flyers flyers = new CampanasProperties(null, null, null, null, null, null, null, null, null, null, null,
                null, null).flyers();

        assertThat(flyers.fondosIa()).isFalse();
        assertThat(flyers.tarifa("deepseek-flash")).isEmpty();
        assertThat(flyers.tarifa(null)).isEmpty();
    }

    @Test
    @DisplayName("application.yaml trae la tarifa oficial de deepseek-flash y el fondo con IA apagado")
    void tarifaDeApplicationYaml() throws IOException {
        Flyers flyers = binderDeApplicationYaml().bind("renaser.campanas", CampanasProperties.class).get().flyers();

        assertThat(flyers.fondosIa()).isFalse();
        Tarifa tarifa = flyers.tarifa("deepseek-flash").orElseThrow();
        assertPrecio(tarifa.pico(), "0.30", "0.006", "1.20");
        assertPrecio(tarifa.valle(), "0.15", "0.003", "0.60");
        assertThat(tarifa.horasPico()).containsExactly("01:00-04:00", "06:00-10:00");
    }

    @Test
    @DisplayName("application.yaml trae el fondo de la entrevista de T042 sin clave, y la tarifa oficial de gpt-image-1-mini")
    void fondosDeApplicationYaml() throws IOException {
        Flyers flyers = binderDeApplicationYaml().bind("renaser.campanas", CampanasProperties.class).get().flyers();

        assertThat(flyers.fondos().url()).isEqualTo("https://api.openai.com/v1");
        assertThat(flyers.fondos().modelo()).isEqualTo("gpt-image-1-mini");
        assertThat(flyers.fondos().calidad()).isEqualTo("medium");
        assertThat(flyers.fondos().tamano()).isEqualTo("1024x1536");
        assertThat(flyers.fondos().tieneClave()).isFalse();
        Tarifa imagen = flyers.tarifa("gpt-image-1-mini").orElseThrow();
        assertPrecio(imagen.pico(), "2.00", "0.20", "8.00");
        assertThat(imagen.valle()).isNull();
    }

    @Test
    @DisplayName("el techo de subida deja pasar la foto de 7 MB del flyer")
    void techoDeSubida() throws IOException {
        Binder binder = binderDeApplicationYaml();
        DataSize archivo = binder.bind("spring.servlet.multipart.max-file-size", DataSize.class).get();
        DataSize peticion = binder.bind("spring.servlet.multipart.max-request-size", DataSize.class).get();

        assertThat(archivo.toBytes()).isGreaterThan(7_340_032L);
        assertThat(peticion.toBytes()).isGreaterThan(archivo.toBytes());
    }

    @Test
    @DisplayName("la hora pico rige de lunes a viernes dentro de sus franjas UTC; el resto del tiempo, valle")
    void horaPico() {
        Tarifa tarifa = new Tarifa(PICO, VALLE, List.of("01:00-04:00", "06:00-10:00"));

        // El 5 de octubre de 2026 es lunes y el 3, sábado.
        assertThat(tarifa.vigente(Instant.parse("2026-10-05T01:00:00Z"))).isSameAs(PICO);
        assertThat(tarifa.vigente(Instant.parse("2026-10-05T03:59:59Z"))).isSameAs(PICO);
        assertThat(tarifa.vigente(Instant.parse("2026-10-05T04:00:00Z"))).isSameAs(VALLE);
        assertThat(tarifa.vigente(Instant.parse("2026-10-05T06:00:00Z"))).isSameAs(PICO);
        assertThat(tarifa.vigente(Instant.parse("2026-10-05T10:00:00Z"))).isSameAs(VALLE);
        // 08:00 en Lima, horario de oficina: valle.
        assertThat(tarifa.vigente(Instant.parse("2026-10-05T13:00:00Z"))).isSameAs(VALLE);
        assertThat(tarifa.vigente(Instant.parse("2026-10-03T02:00:00Z"))).isSameAs(VALLE);
    }

    @Test
    @DisplayName("sin precios de valle o sin franjas rige siempre el de hora pico")
    void sinValle() {
        Instant sabado = Instant.parse("2026-10-03T12:00:00Z");

        assertThat(new Tarifa(PICO, null, List.of("01:00-04:00")).vigente(sabado)).isSameAs(PICO);
        assertThat(new Tarifa(PICO, VALLE, null).vigente(sabado)).isSameAs(PICO);
    }

    @Test
    @DisplayName("una franja mal escrita o un precio incompleto impiden arrancar")
    void configuracionInvalida() {
        assertThatThrownBy(() -> new Tarifa(PICO, VALLE, List.of("04:00-01:00")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("04:00-01:00");
        assertThatThrownBy(() -> new Tarifa(PICO, VALLE, List.of("1-4")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HH:mm-HH:mm");
        assertThatThrownBy(() -> new Tarifa(null, VALLE, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Precio(null, null, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Precio(new BigDecimal("-0.01"), null, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertPrecio(Precio precio, String entrada, String entradaCache, String salida) {
        assertThat(precio.entrada()).isEqualByComparingTo(entrada);
        assertThat(precio.entradaCache()).isEqualByComparingTo(entradaCache);
        assertThat(precio.salida()).isEqualByComparingTo(salida);
    }

    /** application.yaml sin las variables del sistema: los {@code ${…}} toman su valor por defecto. */
    private static Binder binderDeApplicationYaml() throws IOException {
        StandardEnvironment entorno = new StandardEnvironment();
        entorno.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        entorno.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"))
                .forEach(entorno.getPropertySources()::addLast);
        return Binder.get(entorno);
    }
}
