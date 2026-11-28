package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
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
        assertThat(params.get(2)).isEqualTo("Martes 20 de octubre de 09:00 a 18:00");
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
    @DisplayName("recordatorio_evento: nombre, evento, tiempoRestante con dia y horario, sede")
    void recordatorioEnOrden() {
        var params = ParametrosPlantilla.recordatorio(Fixtures.contexto(), Fixtures.eventConfig(), -120,
                Fixtures.DIA);

        assertThat(params).containsExactly(
                "María", "Congreso IA Lima", "2 horas (martes 20 de octubre, de 09:00 a 18:00)",
                "Centro de Convenciones");
    }

    @Test
    @DisplayName("recordatorio_evento: el dia, el horario y la sede son los del dia de esa fila, no los del primero")
    void recordatorioConElLugarDeSuDia() {
        UUID jueves = UUID.randomUUID();
        MessagingContext base = Fixtures.contexto();
        MessagingContext dosDias = new MessagingContext(base.asistenteId(), base.nombre(), base.telefonoE164(),
                base.evento(), List.of(
                        base.dias().get(0),
                        new MessagingContext.Dia(jueves, LocalDate.of(2026, 10, 22), LocalTime.of(17, 0),
                                LocalTime.of(20, 0), new Lugar("Auditorio Umacollo", "Av. Belaúnde 117", null,
                                        null, null))),
                new MessagingContext.Inscripcion(base.inscripcion().estado(), List.of(Fixtures.DIA, jueves)));

        var params = ParametrosPlantilla.recordatorio(dosDias, Fixtures.eventConfig(), -1440, jueves);

        assertThat(params).containsExactly("María", "Congreso IA Lima",
                "24 horas (jueves 22 de octubre, de 17:00 a 20:00)", "Auditorio Umacollo, Av. Belaúnde 117");
    }

    @Test
    @DisplayName("recordatorio_evento sin dia conocido: el primero al que esta inscrita")
    void recordatorioSinDiaUsaElPrimero() {
        var params = ParametrosPlantilla.recordatorio(Fixtures.contexto(), Fixtures.eventConfig(), -60);

        assertThat(params.get(2)).isEqualTo("1 hora (martes 20 de octubre, de 09:00 a 18:00)");
    }

    @Test
    @DisplayName("ningun parametro lleva saltos de linea, tabuladores ni mas de cuatro espacios seguidos (Meta lo rechaza)")
    void parametrosSinSaltosNiEspaciosDeMas() {
        MessagingContext base = Fixtures.contexto();
        MessagingContext sucio = new MessagingContext(base.asistenteId(), "María\n  José", base.telefonoE164(),
                base.evento(), List.of(new MessagingContext.Dia(Fixtures.DIA, Fixtures.FECHA, Fixtures.INICIO,
                        Fixtures.FIN, new Lugar("Hotel\tLibertador", "Calle   Bolívar\r\n     123", null, null, null))),
                base.inscripcion());

        var params = ParametrosPlantilla.recordatorio(sucio, Fixtures.eventConfig(), -120, Fixtures.DIA);

        assertThat(params).allSatisfy(p -> assertThat(p).doesNotContain("\n", "\r", "\t", "     "));
        assertThat(params.get(0)).isEqualTo("María José");
        assertThat(params.get(3)).isEqualTo("Hotel Libertador, Calle Bolívar 123");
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
    @DisplayName("entrada_dia: nombre, evento y el dia con su hora, para preguntar «¿vienes?» por ese dia")
    void entradaDiaLlevaElDiaYLaHora() {
        assertThat(ParametrosPlantilla.entradaDia(Fixtures.contexto(), Fixtures.eventConfig(), Fixtures.DIA))
                .containsExactly("María", "Congreso IA Lima", "Martes 20 de octubre, 9:00 a. m.");
    }

    @Test
    @DisplayName("entrada_dia sin el dia en el contexto: falta un dato de P2, no se inventa")
    void entradaDiaSinDiaNoSeInventa() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> ParametrosPlantilla.entradaDia(sinDias(), Fixtures.eventConfig(), Fixtures.DIA))
                .isInstanceOf(EnvioEjecutor.DatosInsuficientes.class);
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

    private static MessagingContext conLugarDelDia(Lugar lugar) {
        MessagingContext base = Fixtures.contexto();
        return new MessagingContext(base.asistenteId(), base.nombre(), base.telefonoE164(), base.evento(),
                List.of(new MessagingContext.Dia(Fixtures.DIA, Fixtures.FECHA, Fixtures.INICIO, Fixtures.FIN, lugar)),
                base.inscripcion());
    }

    @Test
    @DisplayName("spec 039: virtual con enlace, el parametro 4 dice la sesion en linea con el enlace")
    void recordatorioVirtualConEnlace() {
        var params = ParametrosPlantilla.recordatorio(
                conLugarDelDia(new Lugar(null, null, null, null, null, "https://meet.example/abc")),
                Fixtures.eventConfig(), -120, Fixtures.DIA);

        assertThat(params.get(3)).isEqualTo("la sesión en línea: https://meet.example/abc");
    }

    @Test
    @DisplayName("spec 039: mixta con enlace, sede y direccion y luego el enlace en linea")
    void recordatorioMixtaConEnlace() {
        var params = ParametrosPlantilla.recordatorio(
                conLugarDelDia(new Lugar("Auditorio Umacollo", "Av. Belaúnde 117", null, null, null,
                        "https://meet.example/abc")),
                Fixtures.eventConfig(), -120, Fixtures.DIA);

        assertThat(params.get(3))
                .isEqualTo("Auditorio Umacollo, Av. Belaúnde 117, o en línea: https://meet.example/abc");
    }

    @Test
    @DisplayName("spec 039: presencial sin enlace, identico al de hoy; con saltos de linea sigue limpio")
    void recordatorioSinEnlaceIgualQueAntesYLimpio() {
        Lugar sinEnlace = new Lugar("Auditorio Umacollo", "Av. Belaúnde 117", null, null, null);
        assertThat(ParametrosPlantilla.recordatorio(conLugarDelDia(sinEnlace), Fixtures.eventConfig(), -120,
                Fixtures.DIA).get(3)).isEqualTo("Auditorio Umacollo, Av. Belaúnde 117");

        var conSucio = ParametrosPlantilla.recordatorio(
                conLugarDelDia(new Lugar(null, null, null, null, null, "https://meet.example/a\n b")),
                Fixtures.eventConfig(), -120, Fixtures.DIA);
        assertThat(conSucio.get(3)).doesNotContain("\n", "\r", "\t");
    }
}
