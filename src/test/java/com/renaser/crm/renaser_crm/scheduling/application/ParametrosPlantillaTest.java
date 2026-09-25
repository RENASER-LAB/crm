package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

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
    @DisplayName("confirmacion_registro sin dias de P2: la fecha sale del vault, no el nombre del evento")
    void confirmacionSinDiasUsaElVault() {
        var params = ParametrosPlantilla.confirmacion(sinDias(), Fixtures.eventConfig());

        assertThat(params.get(2)).contains("20").contains("09:00").isNotEqualTo("Congreso IA Lima");
    }

    @Test
    @DisplayName("confirmacion_registro sin ninguna fecha no sale: nunca se inventa")
    void confirmacionSinNingunaFechaNoSale() {
        EventConfig sinFechas = new EventConfig(Fixtures.SLUG, "Congreso IA Lima", null, null, null,
                List.of(), List.of(), 0, 0, 4, 0, null);

        assertThatThrownBy(() -> ParametrosPlantilla.confirmacion(sinDias(), sinFechas))
                .isInstanceOf(EnvioEjecutor.DatosInsuficientes.class);
    }

    private static MessagingContext sinDias() {
        MessagingContext base = Fixtures.contexto();
        return new MessagingContext(base.asistenteId(), base.nombre(), base.telefonoE164(), base.evento(),
                List.of(), new MessagingContext.Inscripcion(base.inscripcion().estado(), List.of()));
    }

    @Test
    @DisplayName("recordatorio_evento: nombre, evento, tiempoRestante, sede")
    void recordatorioEnOrden() {
        var params = ParametrosPlantilla.recordatorio(Fixtures.contexto(), Fixtures.eventConfig(), -120);

        assertThat(params).containsExactly(
                "María", "Congreso IA Lima", "2 horas", "Centro de Convenciones");
    }

    @Test
    @DisplayName("ubicacion y encuesta: nombre y evento")
    void dosParametrosParaUbicacionYEncuesta() {
        assertThat(ParametrosPlantilla.nombreYEvento(Fixtures.contexto(), Fixtures.eventConfig()))
                .containsExactly("María", "Congreso IA Lima");
    }

    @Test
    @DisplayName("entrada_evento: nombre y evento con la hora de ese dia, sin un tercer parametro")
    void entradaLlevaLaHoraDelDia() {
        assertThat(ParametrosPlantilla.entrada(Fixtures.contexto(), Fixtures.eventConfig(), Fixtures.DIA))
                .containsExactly("María", "Congreso IA Lima a las 9:00 a. m.");
    }

    @Test
    @DisplayName("entrada_evento sin dias conocidos: el evento solo, nunca una hora inventada")
    void entradaSinDiaNoInventaHora() {
        assertThat(ParametrosPlantilla.entrada(sinDias(), Fixtures.eventConfig(), Fixtures.DIA))
                .containsExactly("María", "Congreso IA Lima");
    }

    @ParameterizedTest
    @CsvSource({
            "17:00,5:00 p. m.",
            "09:30,9:30 a. m.",
            "12:00,12:00 p. m.",
            "00:15,12:15 a. m.",
    })
    @DisplayName("la hora se dice como en Peru")
    void horaLegible(String hora, String esperado) {
        assertThat(ParametrosPlantilla.horaLegible(java.time.LocalTime.parse(hora))).isEqualTo(esperado);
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
