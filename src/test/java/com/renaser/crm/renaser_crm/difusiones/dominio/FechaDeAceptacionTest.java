package com.renaser.crm.renaser_crm.difusiones.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FechaDeAceptacionTest {

    @Test
    void entiendeLasFormasDeEscribirUnaFecha() {
        assertThat(FechaDeAceptacion.normalizar("2026-11-03")).isEqualTo("2026-11-03");
        assertThat(FechaDeAceptacion.normalizar("3/11/2026")).isEqualTo("2026-11-03");
        assertThat(FechaDeAceptacion.normalizar("03/11/2026")).isEqualTo("2026-11-03");
        assertThat(FechaDeAceptacion.normalizar("2026-11-03T10:15:00")).isEqualTo("2026-11-03");
    }

    @Test
    void unNumeroDeSerieDeExcelEsUnaFecha() {
        assertThat(FechaDeAceptacion.normalizar("46329")).isEqualTo("2026-11-03");
        assertThat(FechaDeAceptacion.normalizar("46329.5")).isEqualTo("2026-11-03");
    }

    @Test
    void loQueNoSeEntiendeSeGuardaTalCualPorqueSoloEsEvidencia() {
        assertThat(FechaDeAceptacion.normalizar("  el lunes ")).isEqualTo("el lunes");
    }

    @Test
    void sinFechaNoHayNada() {
        assertThat(FechaDeAceptacion.normalizar(null)).isNull();
        assertThat(FechaDeAceptacion.normalizar("  ")).isNull();
    }

    @Test
    void unTextoMuyLargoSeRecorta() {
        assertThat(FechaDeAceptacion.normalizar("x".repeat(500))).hasSize(60);
    }
}
