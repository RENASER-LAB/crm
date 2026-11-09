package com.renaser.crm.renaser_crm.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EtiquetaMensajeTest {

    @Test
    void laEntradaDelDiaTieneSuEtiquetaYLasDemasSiguenIgual() {
        assertThat(EtiquetaMensaje.dePlantilla("entrada_dia")).isEqualTo("Entrada del día con «¿vienes?»");
        assertThat(EtiquetaMensaje.dePlantilla("entrada_evento")).isEqualTo("Entrada del evento");
        assertThat(EtiquetaMensaje.dePlantilla("plantilla_nueva")).isEqualTo("plantilla_nueva");
    }
}
