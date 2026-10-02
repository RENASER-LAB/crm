package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.api.dto.PanelIndicadores;
import com.renaser.crm.renaser_crm.api.dto.PanelPeriodo;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** El periodo de Inicio y la variación de sus tarjetas (specs/004, T018). */
class PanelPeriodoTest {

    private static final LocalDate HOY = LocalDate.of(2026, 10, 2);
    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    @Test
    @DisplayName("SEMANA son los últimos 7 días contando hoy, y el anterior los 7 de antes")
    void semana() {
        assertThat(PanelPeriodo.SEMANA.actual(HOY))
                .isEqualTo(new PanelPeriodo.Rango(LocalDate.of(2026, 9, 26), HOY));
        assertThat(PanelPeriodo.SEMANA.anterior(HOY))
                .isEqualTo(new PanelPeriodo.Rango(LocalDate.of(2026, 9, 19), LocalDate.of(2026, 9, 25)));
    }

    @Test
    @DisplayName("MES son los últimos 30 días, y el anterior los 30 de antes")
    void mes() {
        assertThat(PanelPeriodo.MES.actual(HOY))
                .isEqualTo(new PanelPeriodo.Rango(LocalDate.of(2026, 9, 3), HOY));
        assertThat(PanelPeriodo.MES.anterior(HOY))
                .isEqualTo(new PanelPeriodo.Rango(LocalDate.of(2026, 8, 4), LocalDate.of(2026, 9, 2)));
    }

    @Test
    @DisplayName("el rango se corta a medianoche de Lima, no de UTC")
    void corteEnLima() {
        PanelPeriodo.Rango semana = PanelPeriodo.SEMANA.actual(HOY);
        assertThat(semana.inicio(LIMA)).isEqualTo(Instant.parse("2026-09-26T05:00:00Z"));
        assertThat(semana.fin(LIMA)).isEqualTo(Instant.parse("2026-10-03T05:00:00Z"));
    }

    @Test
    @DisplayName("la variación lleva un decimal y es nula si no hay con qué comparar")
    void variacion() {
        assertThat(PanelIndicadores.variacion(3, 2L)).isEqualTo(50.0);
        assertThat(PanelIndicadores.variacion(1, 3L)).isEqualTo(-66.7);
        assertThat(PanelIndicadores.variacion(5, 5L)).isEqualTo(0.0);
        assertThat(PanelIndicadores.variacion(2, 0L)).isNull();
        assertThat(PanelIndicadores.variacion(2, null)).isNull();
    }
}
