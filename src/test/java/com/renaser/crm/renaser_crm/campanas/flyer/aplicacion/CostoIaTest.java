package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties.Precio;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties.Tarifa;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * El costo de un uso de IA (specs/003, T026), con la tarifa oficial de {@code deepseek-flash} que
 * carga {@code application.yaml}: USD por millón de tokens, pico de lunes a viernes de 01:00 a 04:00
 * y de 06:00 a 10:00 UTC.
 */
class CostoIaTest {

    private static final Optional<Tarifa> DEEPSEEK = Optional.of(new Tarifa(
            new Precio(new BigDecimal("0.30"), new BigDecimal("0.006"), new BigDecimal("1.20")),
            new Precio(new BigDecimal("0.15"), new BigDecimal("0.003"), new BigDecimal("0.60")),
            List.of("01:00-04:00", "06:00-10:00")));

    /** Lunes 5 de octubre de 2026, 02:00 UTC: hora pico. */
    private static final Instant PICO = Instant.parse("2026-10-05T02:00:00Z");
    /** El mismo lunes a las 12:00 UTC: valle. */
    private static final Instant VALLE = Instant.parse("2026-10-05T12:00:00Z");

    @Test
    @DisplayName("hora pico: 400 de entrada a 0,30, 800 en caché a 0,006 y 300 de salida a 1,20")
    void pico() {
        // (400 × 0,30 + 800 × 0,006 + 300 × 1,20) / 1 000 000 = 0,0004848 → 0,000485
        assertThat(CostoIa.calcular(DEEPSEEK, 1200, 800, 300, PICO)).isEqualByComparingTo("0.000485");
    }

    @Test
    @DisplayName("valle: los mismos tokens, a la mitad")
    void valle() {
        // (400 × 0,15 + 800 × 0,003 + 300 × 0,60) / 1 000 000 = 0,0002424 → 0,000242
        assertThat(CostoIa.calcular(DEEPSEEK, 1200, 800, 300, VALLE)).isEqualByComparingTo("0.000242");
        assertThat(CostoIa.calcular(DEEPSEEK, 1200, 800, 300, Instant.parse("2026-10-10T02:00:00Z")))
                .as("un sábado siempre es valle").isEqualByComparingTo("0.000242");
    }

    @Test
    @DisplayName("sin la caché informada, toda la entrada se cobra sin caché: el costo es un techo")
    void sinCacheInformada() {
        // (1200 × 0,30 + 300 × 1,20) / 1 000 000 = 0,00072
        assertThat(CostoIa.calcular(DEEPSEEK, 1200, null, 300, PICO)).isEqualByComparingTo("0.000720");
    }

    @Test
    @DisplayName("sin precio de caché en la tarifa, la caché se cobra como entrada")
    void tarifaSinPrecioDeCache() {
        Optional<Tarifa> sinCache = Optional.of(new Tarifa(
                new Precio(new BigDecimal("0.30"), null, new BigDecimal("1.20")), null, List.of()));
        assertThat(CostoIa.calcular(sinCache, 1200, 800, 300, PICO)).isEqualByComparingTo("0.000720");
    }

    @Test
    @DisplayName("sin tarifa o sin entrada o salida, el costo es desconocido (null), nunca 0")
    void desconocido() {
        assertThat(CostoIa.calcular(Optional.empty(), 1200, 800, 300, PICO)).isNull();
        assertThat(CostoIa.calcular(DEEPSEEK, null, null, 300, PICO)).isNull();
        assertThat(CostoIa.calcular(DEEPSEEK, 1200, 800, null, PICO)).isNull();
    }

    @Test
    @DisplayName("sin tokens no es lo mismo que cero tokens: cero cuesta cero")
    void ceroTokens() {
        assertThat(CostoIa.calcular(DEEPSEEK, 0, 0, 0, PICO)).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
