package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.api.EtapaOportunidad.Derivada;
import com.renaser.crm.renaser_crm.api.EtapaOportunidad.Motivo;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Cómo cae cada persona en el pipeline, sin que nadie teclee nada. */
class EtapaOportunidadTest {

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "REGISTRADO, INSCRITO", "CONFIRMADO, CONFIRMADO", "ASISTIO, ASISTIO", "RESPONDIO, ASISTIO",
            "CANCELADO, PERDIDO", "NO_SHOW, PERDIDO", "BAJA, PERDIDO"})
    void conAsistenteMandaSuEstado(Estado estado, EtapaOportunidad esperada) {
        // La temperatura ya no importa: se inscribió.
        assertThat(EtapaOportunidad.derivar(estado, Temperatura.FRIO, false, false).etapa()).isEqualTo(esperada);
    }

    @Test
    void sinAsistenteMandaLaTemperatura() {
        assertThat(EtapaOportunidad.derivar(null, Temperatura.FRIO, false, false))
                .isEqualTo(new Derivada(EtapaOportunidad.NUEVO, null));
        assertThat(EtapaOportunidad.derivar(null, Temperatura.TIBIO, false, false).etapa())
                .isEqualTo(EtapaOportunidad.INTERESADO);
        assertThat(EtapaOportunidad.derivar(null, Temperatura.CALIENTE, false, false).etapa())
                .isEqualTo(EtapaOportunidad.INTERESADO);
        assertThat(EtapaOportunidad.derivar(null, null, false, false).etapa()).isEqualTo(EtapaOportunidad.NUEVO);
    }

    @Test
    void cadaPerdidaDicePorQue() {
        assertThat(EtapaOportunidad.derivar(Estado.CANCELADO, null, false, false).motivo()).isEqualTo(Motivo.CANCELADO);
        assertThat(EtapaOportunidad.derivar(Estado.NO_SHOW, null, false, false).motivo()).isEqualTo(Motivo.NO_SHOW);
        assertThat(EtapaOportunidad.derivar(Estado.BAJA, null, false, false).motivo()).isEqualTo(Motivo.BAJA);
        assertThat(EtapaOportunidad.motivoLegible(Motivo.NO_SHOW)).isEqualTo("No vino");
        assertThat(EtapaOportunidad.motivoLegible(null)).isNull();
    }

    @Test
    void laBajaPorTelefonoGanaAunqueHayaAsistido() {
        assertThat(EtapaOportunidad.derivar(Estado.ASISTIO, null, true, false))
                .isEqualTo(new Derivada(EtapaOportunidad.PERDIDO, Motivo.BAJA));
        assertThat(EtapaOportunidad.derivar(null, Temperatura.CALIENTE, true, false).motivo()).isEqualTo(Motivo.BAJA);
    }

    @Test
    void loQueMarcoElEquipoMandaSobreTodo() {
        assertThat(EtapaOportunidad.derivar(Estado.CONFIRMADO, Temperatura.CALIENTE, true, true))
                .isEqualTo(new Derivada(EtapaOportunidad.PERDIDO, Motivo.A_MANO));
    }

    @Test
    void lasColumnasVanEnElOrdenDelEmbudo() {
        assertThat(EtapaOportunidad.values()).extracting(EtapaOportunidad::etiqueta)
                .containsExactly("Nuevo", "Interesado", "Inscrito", "Confirmado", "Asistió", "Cita", "Cliente", "Perdido");
    }

    @Test
    void citaYClienteLasMarcaUnaPersonaYGananAlCalculo() {
        assertThat(EtapaOportunidad.derivar(Estado.CONFIRMADO, Temperatura.CALIENTE, false, false, EtapaOportunidad.CITA))
                .isEqualTo(new Derivada(EtapaOportunidad.CITA, null));
        assertThat(EtapaOportunidad.derivar(null, Temperatura.FRIO, false, false, EtapaOportunidad.CLIENTE).etapa())
                .isEqualTo(EtapaOportunidad.CLIENTE);
        // Sin marca (o con una etapa que no se marca a mano) manda lo calculado.
        assertThat(EtapaOportunidad.derivar(Estado.CONFIRMADO, null, false, false, null).etapa())
                .isEqualTo(EtapaOportunidad.CONFIRMADO);
        assertThat(EtapaOportunidad.derivar(Estado.CONFIRMADO, null, false, false, EtapaOportunidad.ASISTIO).etapa())
                .isEqualTo(EtapaOportunidad.CONFIRMADO);
    }

    @Test
    void laBajaYPerdidoAManoGananALaMarca() {
        assertThat(EtapaOportunidad.derivar(Estado.ASISTIO, null, true, false, EtapaOportunidad.CLIENTE))
                .isEqualTo(new Derivada(EtapaOportunidad.PERDIDO, Motivo.BAJA));
        assertThat(EtapaOportunidad.derivar(Estado.ASISTIO, null, false, true, EtapaOportunidad.CITA))
                .isEqualTo(new Derivada(EtapaOportunidad.PERDIDO, Motivo.A_MANO));
    }
}
