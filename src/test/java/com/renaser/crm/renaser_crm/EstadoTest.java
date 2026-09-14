package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** La máquina de estados como dato: BAJA es terminal y la línea buena es la del contrato. */
class EstadoTest {

    @Test
    void laLineaPrincipalEsValida() {
        assertThat(Estado.REGISTRADO.puedeIrA(Estado.CONFIRMADO)).isTrue();
        assertThat(Estado.CONFIRMADO.puedeIrA(Estado.ASISTIO)).isTrue();
        assertThat(Estado.ASISTIO.puedeIrA(Estado.RESPONDIO)).isTrue();
    }

    @Test
    void noSeSaltanPasosIndebidos() {
        assertThat(Estado.REGISTRADO.puedeIrA(Estado.RESPONDIO)).isFalse();
        assertThat(Estado.REGISTRADO.puedeIrA(Estado.NO_SHOW)).isFalse();
        assertThat(Estado.RESPONDIO.puedeIrA(Estado.CONFIRMADO)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(Estado.class)
    void deBajaNoSeSale(Estado destino) {
        assertThat(Estado.BAJA.puedeIrA(destino)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = Estado.class, names = "BAJA", mode = EnumSource.Mode.EXCLUDE)
    void aBajaSeLlegaDesdeCualquierSitio(Estado origen) {
        assertThat(origen.puedeIrA(Estado.BAJA)).isTrue();
    }

    @Test
    void soloBajaEsTerminal() {
        assertThat(Estado.BAJA.esTerminal()).isTrue();
        assertThat(Estado.CANCELADO.esTerminal()).isFalse();
    }
}
