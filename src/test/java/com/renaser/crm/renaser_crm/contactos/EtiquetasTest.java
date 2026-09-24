package com.renaser.crm.renaser_crm.contactos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** «VIP», « vip » y «Vip» son la misma etiqueta al guardar y al filtrar. */
class EtiquetasTest {

    @Test
    void normalizaEspaciosYMayusculasPeroRespetaLasTildes() {
        assertThat(Etiquetas.normalizar("  Pregunta   por BECA ")).isEqualTo("pregunta por beca");
        assertThat(Etiquetas.normalizar("Arequipa-Sur")).isEqualTo("arequipa-sur");
        assertThat(Etiquetas.normalizar("Pidió FACTURA")).isEqualTo("pidió factura");
        assertThat(Etiquetas.normalizar("año_2026")).isEqualTo("año_2026");
    }

    @Test
    void rechazaVaciasLargasYConSimbolos() {
        assertThatThrownBy(() -> Etiquetas.normalizar("   ")).hasMessageContaining("Escribe");
        assertThatThrownBy(() -> Etiquetas.normalizar(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Etiquetas.normalizar("x".repeat(41))).hasMessageContaining("40");
        assertThatThrownBy(() -> Etiquetas.normalizar("<b>")).hasMessageContaining("letras");
        assertThat(Etiquetas.normalizar("x".repeat(40))).hasSize(40);
    }

    @Test
    void paraFiltrarNoLanzaYSinTextoNoFiltra() {
        assertThat(Etiquetas.paraFiltro(" VIP ")).isEqualTo("vip");
        assertThat(Etiquetas.paraFiltro("<b>")).isEqualTo("<b>");
        assertThat(Etiquetas.paraFiltro("  ")).isNull();
        assertThat(Etiquetas.paraFiltro(null)).isNull();
    }
}
