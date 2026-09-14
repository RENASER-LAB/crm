package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.renaser.crm.renaser_crm.Fixtures;

/**
 * El orden de {@code {{1}}…{{n}}} es lo único que separa un mensaje correcto de uno que manda
 * la sede donde va el nombre. Estos tests lo fijan contra {@code contracts/templates.md}.
 */
class ParametrosPlantillaTest {

    @Test
    @DisplayName("confirmacion_registro: nombre, evento, fecha")
    void confirmacionEnOrden() {
        var params = ParametrosPlantilla.confirmacion(Fixtures.contexto(), Fixtures.eventConfig());

        assertThat(params).hasSize(3);
        assertThat(params.get(0)).isEqualTo("María");
        assertThat(params.get(1)).isEqualTo("Congreso IA Lima");
        assertThat(params.get(2)).contains("20").contains("09:00");
    }

    @Test
    @DisplayName("recordatorio_evento: nombre, evento, tiempoRestante, sede")
    void recordatorioEnOrden() {
        var params = ParametrosPlantilla.recordatorio(Fixtures.contexto(), Fixtures.eventConfig(), -120);

        assertThat(params).containsExactly(
                "María", "Congreso IA Lima", "2 horas", "Centro de Convenciones");
    }

    @Test
    @DisplayName("ubicacion, qr y encuesta: nombre y evento")
    void dosParametrosParaLasOtrasTres() {
        assertThat(ParametrosPlantilla.nombreYEvento(Fixtures.contexto(), Fixtures.eventConfig()))
                .containsExactly("María", "Congreso IA Lima");
    }

    @ParameterizedTest
    @CsvSource({
            "1,1 minuto",
            "4,4 minutos",
            "30,30 minutos",
            "60,1 hora",
            "120,2 horas",
            "90,1 hora y 30 minutos"
    })
    @DisplayName("el tiempo restante se dice en castellano llano")
    void tiempoRestanteLegible(int minutos, String esperado) {
        assertThat(ParametrosPlantilla.tiempoRestante(minutos)).isEqualTo(esperado);
    }
}
